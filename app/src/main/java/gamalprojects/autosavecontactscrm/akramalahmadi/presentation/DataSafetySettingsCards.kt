package gamalsolutions.gamalprojects.autosavecontactscrm.presentation

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.DeleteSelectedContactsResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.PurgeContactsResult

@Composable
fun DeleteSelectedContactsDialog(
    selectedContacts: List<Contact>,
    viewModel: CrmViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val isDeleting by viewModel.isDeletingSelected.collectAsStateWithLifecycle()

    var deleteFromPhonebook by remember { mutableStateOf(true) }
    var alsoBlockNumbers by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Default.DeleteSweep,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = tr(
                    "حذف الجهات المحددة (${selectedContacts.size})",
                    "Delete Selected Contacts (${selectedContacts.size})"
                ),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = tr(
                        "سيتم حذف الجهات التي اخترتها فقط (${selectedContacts.size} جهة اتصال) ولن تتأثر بقية جهات الاتصال.",
                        "Only the contacts you selected (${selectedContacts.size}) will be deleted. All other contacts will stay untouched."
                    ),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = deleteFromPhonebook,
                        onCheckedChange = { deleteFromPhonebook = it },
                        enabled = !isDeleting,
                        modifier = Modifier.testTag("delete_selected_option_phonebook")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tr(
                            "حذف الجهات المحددة من دليل الهاتف أيضاً",
                            "Also remove selected contacts from phonebook"
                        ),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = alsoBlockNumbers,
                        onCheckedChange = { alsoBlockNumbers = it },
                        enabled = !isDeleting,
                        modifier = Modifier.testTag("delete_selected_option_block")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tr(
                            "إضافة الأرقام المحددة لقائمة الحظر لمنع حفظها مجدداً",
                            "Add selected numbers to blocklist to prevent future auto-save"
                        ),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = tr(
                            "تنبيه: يبقى عدد الاستخدام الفعلي محسوباً ضمن حد الخطة حتى بعد الحذف.",
                            "Note: Plan usage count remains tracked even after deletion."
                        ),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isDeleting && selectedContacts.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                onClick = {
                    viewModel.deleteSelectedContacts(
                        targets = selectedContacts,
                        deleteFromPhonebook = deleteFromPhonebook,
                        alsoBlockNumbers = alsoBlockNumbers
                    ) { result: DeleteSelectedContactsResult ->
                        val msg = buildString {
                            if (appLanguage == AppLanguage.ARABIC) {
                                append("تم حذف ${result.deletedFromApp} جهة محددة من التطبيق")
                                if (deleteFromPhonebook) {
                                    if (result.hadPhonebookPermission) {
                                        append(" وحذف ${result.deletedFromPhonebook} من دليل الهاتف")
                                    } else {
                                        append(" (بدون حذف الهاتف لعدم منح الصلاحية)")
                                    }
                                }
                                if (alsoBlockNumbers) {
                                    append(" وإضافتها لقائمة الحظر")
                                }
                                append(".")
                            } else {
                                append("Deleted ${result.deletedFromApp} selected contacts from app")
                                if (deleteFromPhonebook) {
                                    if (result.hadPhonebookPermission) {
                                        append(" and removed ${result.deletedFromPhonebook} from phonebook")
                                    } else {
                                        append(" (phonebook skipped: missing permission)")
                                    }
                                }
                                if (alsoBlockNumbers) {
                                    append(" and blocked them")
                                }
                                append(".")
                            }
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        onDismiss()
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_delete_selected_button")
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onError
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (isDeleting) tr("جارٍ الحذف...", "Deleting...") else tr("حذف المحدد", "Delete Selected"),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isDeleting,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = tr("إلغاء", "Cancel"))
            }
        }
    )
}

@Composable
fun PurgeSavedContactsDialog(
    savedCount: Int,
    viewModel: CrmViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val isPurging by viewModel.isPurgingContacts.collectAsStateWithLifecycle()

    var deleteFromPhonebook by remember { mutableStateOf(true) }
    var clearLogsAndEvents by remember { mutableStateOf(false) }
    var resetCounter by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isPurging) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Default.DeleteSweep,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = tr("تفريغ الجهات المحفوظة", "Clear Saved Contacts"),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = tr(
                        "سيتم تفريغ جميع الجهات المحفوظة في التطبيق ($savedCount جهة اتصال). لا تقلق: لن تُمس جهاتك الشخصية غير المرتبطة بالتطبيق.",
                        "This will clear all saved contacts in the app ($savedCount contacts). Your unrelated personal contacts will not be touched."
                    ),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = deleteFromPhonebook,
                        onCheckedChange = { deleteFromPhonebook = it },
                        enabled = !isPurging,
                        modifier = Modifier.testTag("purge_option_phonebook")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tr(
                            "حذف الجهات التي أضافها التطبيق من دليل الهاتف أيضاً",
                            "Also remove app-added contacts from phonebook"
                        ),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = clearLogsAndEvents,
                        onCheckedChange = { clearLogsAndEvents = it },
                        enabled = !isPurging,
                        modifier = Modifier.testTag("purge_option_logs")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tr(
                            "مسح سجل المراجعة والأحداث أيضاً",
                            "Also clear audit logs and events"
                        ),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = resetCounter,
                        onCheckedChange = { resetCounter = it },
                        enabled = !isPurging,
                        modifier = Modifier.testTag("purge_option_reset_counter")
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tr(
                            "إعادة تصفير العداد التسلسلي ليبدأ من 1",
                            "Reset sequential counter back to 1"
                        ),
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = tr(
                            "تنبيه: يبقى عدد الاستخدام الفعلي محسوباً ضمن حد الخطة حتى بعد التفريغ.",
                            "Note: Plan usage count remains tracked even after clearing."
                        ),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isPurging,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                onClick = {
                    viewModel.purgeAllSavedContacts(
                        deleteFromPhonebook = deleteFromPhonebook,
                        clearLogsAndEvents = clearLogsAndEvents,
                        resetCounter = resetCounter
                    ) { result: PurgeContactsResult ->
                        val msg = buildString {
                            if (appLanguage == AppLanguage.ARABIC) {
                                append("تم تفريغ ${result.deletedFromApp} جهة من التطبيق")
                                if (deleteFromPhonebook) {
                                    if (result.hadPhonebookPermission) {
                                        append(" وحذف ${result.deletedFromPhonebook} من دليل الهاتف")
                                    } else {
                                        append(" (بدون حذف الهاتف لعدم منح الصلاحية)")
                                    }
                                }
                                append(".")
                            } else {
                                append("Cleared ${result.deletedFromApp} contacts from app")
                                if (deleteFromPhonebook) {
                                    if (result.hadPhonebookPermission) {
                                        append(" and removed ${result.deletedFromPhonebook} from phonebook")
                                    } else {
                                        append(" (phonebook skipped: missing permission)")
                                    }
                                }
                                append(".")
                            }
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        onDismiss()
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_purge_contacts_button")
            ) {
                if (isPurging) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onError
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (isPurging) tr("جارٍ التفريغ...", "Clearing...") else tr("تفريغ الآن", "Clear Now"),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isPurging,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = tr("إلغاء", "Cancel"))
            }
        }
    )
}

@Composable
fun PushNameAndGroupSettingsCard(viewModel: CrmViewModel) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val includePushName by viewModel.includePushName.collectAsStateWithLifecycle()
    val skipGroupNotifications by viewModel.skipGroupNotifications.collectAsStateWithLifecycle()
    val customGroupEnabled by viewModel.customGroupEnabled.collectAsStateWithLifecycle()
    val customGroupName by viewModel.customGroupName.collectAsStateWithLifecycle()
    var groupNameInput by remember(customGroupName) { mutableStateOf(customGroupName) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("push_name_group_settings_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderSpecial,
                        contentDescription = tr("الاسم والمجموعة", "Name & Group"),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("اسم العميل وعزل المجموعة", "Client Push Name & Group Isolation"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = tr(
                            "تحسين جودة التسمية وتنظيم الجهات الجديدة في مجموعة مستقلة بدليل الهاتف.",
                            "Improve contact naming and isolate new saves inside a dedicated phonebook group."
                        ),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Include Push Name toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("إضافة اسم المرسل من واتساب (Push Name)", "Append WhatsApp Push Name"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = tr(
                            "يحفظ العميل بصيغة: عميل 3516 - أحمد عند توفر اسمه في الإشعار.",
                            "Saves contacts as: Client 3516 - Ahmed when present in notifications."
                        ),
                        fontSize = 10.sp,
                        color = Color.Gray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = includePushName,
                    onCheckedChange = { viewModel.setIncludePushNameEnabled(it) },
                    modifier = Modifier.testTag("toggle_include_push_name")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Skip Group Notifications toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("تجاهل إشعارات المجموعات", "Skip Group Notifications"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = tr(
                            "يمنع حفظ أرقام السبام والمشاركين داخل مجموعات واتساب تلقائياً.",
                            "Prevents auto-saving numbers from WhatsApp group chats."
                        ),
                        fontSize = 10.sp,
                        color = Color.Gray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = skipGroupNotifications,
                    onCheckedChange = { viewModel.setSkipGroupNotificationsEnabled(it) },
                    modifier = Modifier.testTag("toggle_skip_group_notifications")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = Color.Gray.copy(alpha = 0.2f))
            Spacer(modifier = Modifier.height(10.dp))

            // Custom Group Isolation toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("عزل الجهات في مجموعة مستقلة", "Isolate in Dedicated Group"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = tr(
                            "يضع كل جهة اتصال يضيفها التطبيق في مجموعة خاصة لتسهيل الفرز والتفريغ.",
                            "Assigns every app-saved contact to a separate group for easy cleanup."
                        ),
                        fontSize = 10.sp,
                        color = Color.Gray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = customGroupEnabled,
                    onCheckedChange = { viewModel.setCustomGroupEnabled(it) },
                    modifier = Modifier.testTag("toggle_custom_group")
                )
            }

            if (customGroupEnabled) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = groupNameInput,
                        onValueChange = { groupNameInput = it },
                        label = { Text(tr("اسم المجموعة", "Group Name")) },
                        placeholder = { Text(AppPreferences.DEFAULT_CUSTOM_GROUP_NAME) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("custom_group_name_input")
                    )
                    Button(
                        onClick = {
                            val saved = viewModel.updateCustomGroupName(groupNameInput)
                            groupNameInput = saved
                            Toast.makeText(
                                context,
                                trText(appLanguage, "تم حفظ اسم المجموعة: $saved", "Group name saved: $saved"),
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("save_custom_group_button")
                    ) {
                        Text(tr("حفظ", "Save"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun BlocklistSettingsCard(viewModel: CrmViewModel) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val blocklist by viewModel.blocklist.collectAsStateWithLifecycle()
    var inputNumber by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("blocklist_settings_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = tr("قائمة الحظر", "Blocklist"),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("قائمة الحظر والاستثناءات (Blocklist)", "Blocklist & Exclusions"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = tr(
                            "أضف رقماً كاملاً أو بادئة (مثل 96770) لمنع حفظ أرقام السبام تلقائياً.",
                            "Add a full number or prefix (e.g. 96770) to prevent auto-saving spam."
                        ),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputNumber,
                    onValueChange = { inputNumber = it },
                    placeholder = { Text(tr("مثال: +967770000000 أو 96770", "e.g. +967770000000 or 96770"), fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("blocklist_input")
                )
                Button(
                    onClick = {
                        val added = viewModel.addToBlocklist(inputNumber)
                        if (added) {
                            inputNumber = ""
                            Toast.makeText(
                                context,
                                trText(appLanguage, "تمت الإضافة إلى قائمة الحظر", "Added to blocklist"),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                trText(appLanguage, "أدخل رقماً أو بادئة صالحة (3 أرقام على الأقل) غير مكررة", "Enter a valid unique number or prefix (3+ digits)"),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("add_blocklist_button")
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(tr("حظر", "Block"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            if (blocklist.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    blocklist.forEach { entry ->
                        InputChip(
                            selected = true,
                            onClick = { viewModel.removeFromBlocklist(entry) },
                            label = { Text(entry, fontSize = 12.sp) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = tr("إزالة $entry", "Remove $entry"),
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("blocklist_chip_$entry")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { viewModel.clearBlocklist() },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clear_blocklist_button")
                    ) {
                        Text(
                            text = tr("مسح القائمة (${blocklist.size})", "Clear list (${blocklist.size})"),
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PurgeContactsSettingsCard(viewModel: CrmViewModel) {
    val allContacts by viewModel.allContacts.collectAsStateWithLifecycle()
    val isPurging by viewModel.isPurgingContacts.collectAsStateWithLifecycle()
    var showConfirmDialog by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("purge_contacts_settings_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = tr("تفريغ الجهات المحفوظة", "Clear Saved Contacts"),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("تفريغ الجهات المحفوظة والتراجع (Rollback)", "One-Tap Purge & Rollback"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = tr(
                            "احذف جميع الجهات التي أضافها التطبيق دفعة واحدة مع حماية جهاتك الشخصية.",
                            "Remove all app-saved contacts in one tap while protecting personal contacts."
                        ),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.PersonOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("الجهات المحفوظة حالياً في التطبيق:", "Contacts currently saved:"),
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = "${allContacts.size}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = { showConfirmDialog = true },
                enabled = !isPurging && allContacts.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_purge_all_button")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = tr("تفريغ الجهات المحفوظة بضغطة زر", "Clear All Saved Contacts"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        }
    }

    if (showConfirmDialog) {
        PurgeSavedContactsDialog(
            savedCount = allContacts.size,
            viewModel = viewModel,
            onDismiss = { showConfirmDialog = false }
        )
    }
}
