@file:OptIn(ExperimentalMaterial3Api::class)

package gamalsolutions.gamalprojects.autosavecontactscrm.presentation

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContactPage
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gamalsolutions.gamalprojects.autosavecontactscrm.R
import gamalsolutions.gamalprojects.autosavecontactscrm.database.Contact
import gamalsolutions.gamalprojects.autosavecontactscrm.export.ExportFormat
import gamalsolutions.gamalprojects.autosavecontactscrm.export.ExportManager
import gamalsolutions.gamalprojects.autosavecontactscrm.export.ShareChannel
import gamalsolutions.gamalprojects.autosavecontactscrm.export.ShareOutcome

@Composable
fun ExportScreen(viewModel: CrmViewModel) {
    val allContacts by viewModel.allContacts.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ExportAndShareOptionsPanel(
                allContacts = allContacts,
                initialFilter = "الكل",
                allowSourceSelection = true,
                viewModel = viewModel,
                onActionCompleted = {}
            )
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
fun ExportContactsModalSheet(
    contactsSubset: List<Contact>,
    activeFilterLabel: String,
    viewModel: CrmViewModel,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr("تصدير ومشاركة الجهات المحفوظة", "Export & Share Saved Contacts"),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = tr("إغلاق", "Close"))
                }
            }

            ExportAndShareOptionsPanel(
                allContacts = contactsSubset,
                initialFilter = activeFilterLabel,
                allowSourceSelection = false,
                viewModel = viewModel,
                onActionCompleted = onDismiss
            )
        }
    }
}

@Composable
fun SingleContactShareModalSheet(
    contact: Contact,
    viewModel: CrmViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("مشاركة جهة الاتصال", "Share Contact"),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${contact.name} • ${contact.originalPhone}",
                        fontSize = 12.sp,
                        color = Color.Gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = tr("إغلاق", "Close"))
                }
            }

            ShareChannelsGrid(
                context = context,
                appLanguage = appLanguage,
                isBusy = false,
                enabled = true,
                onSelectChannel = { channel ->
                    val format = if (channel == ShareChannel.WHATSAPP_TEXT) ExportFormat.CSV else ExportFormat.VCF
                    viewModel.shareExport(
                        activityContext = context,
                        contactsToExport = listOf(contact),
                        fileName = contact.name.ifBlank { contact.phone },
                        format = format,
                        channel = channel
                    ) { outcome ->
                        handleShareOutcomeToast(context, appLanguage, outcome)
                        if (outcome is ShareOutcome.Launched) onDismiss()
                    }
                }
            )
        }
    }
}

@Composable
private fun ExportAndShareOptionsPanel(
    allContacts: List<Contact>,
    initialFilter: String,
    allowSourceSelection: Boolean,
    viewModel: CrmViewModel,
    onActionCompleted: () -> Unit
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current

    var selectedSource by remember(initialFilter) { mutableStateOf(initialFilter) }
    var selectedDateFilter by remember { mutableStateOf(ContactDateFilter.ALL) }
    var selectedFormat by remember { mutableStateOf(ExportFormat.XLSX) }
    var fileNameInput by remember(initialFilter) {
        mutableStateOf(ExportManager.defaultBaseFileName(initialFilter))
    }
    var userEditedFileName by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    val exportFolderUri by viewModel.exportFolderUri.collectAsStateWithLifecycle()
    val exportFolderLabel by viewModel.exportFolderLabel.collectAsStateWithLifecycle()

    val targetContacts = remember(allContacts, selectedSource, selectedDateFilter, allowSourceSelection) {
        allContacts.filter { contact ->
            val srcMatch = !allowSourceSelection || selectedSource == "الكل" || matchesContactFilter(contact, selectedSource)
            srcMatch && matchesDateFilter(contact, selectedDateFilter)
        }
    }

    val finalFileName = remember(fileNameInput, selectedFormat) {
        ExportManager.sanitizeFileName(fileNameInput, selectedFormat)
    }

    // Typed CreateDocument SAF launchers for each supported MIME type
    val createXlsxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.XLSX.mimeType)
    ) { uri ->
        if (uri != null) {
            isExporting = true
            viewModel.saveExportToUri(uri, targetContacts, ExportFormat.XLSX) { ok ->
                isExporting = false
                Toast.makeText(
                    context,
                    if (ok) {
                        trText(appLanguage, "تم حفظ ملف Excel ($finalFileName) بنجاح", "Saved Excel file ($finalFileName)")
                    } else {
                        trText(appLanguage, "تعذر حفظ الملف", "Unable to save file")
                    },
                    Toast.LENGTH_LONG
                ).show()
                if (ok) onActionCompleted()
            }
        }
    }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.CSV.mimeType)
    ) { uri ->
        if (uri != null) {
            isExporting = true
            viewModel.saveExportToUri(uri, targetContacts, ExportFormat.CSV) { ok ->
                isExporting = false
                Toast.makeText(
                    context,
                    if (ok) {
                        trText(appLanguage, "تم حفظ ملف CSV ($finalFileName) بنجاح", "Saved CSV file ($finalFileName)")
                    } else {
                        trText(appLanguage, "تعذر حفظ الملف", "Unable to save file")
                    },
                    Toast.LENGTH_LONG
                ).show()
                if (ok) onActionCompleted()
            }
        }
    }

    val createVcfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ExportFormat.VCF.mimeType)
    ) { uri ->
        if (uri != null) {
            isExporting = true
            viewModel.saveExportToUri(uri, targetContacts, ExportFormat.VCF) { ok ->
                isExporting = false
                Toast.makeText(
                    context,
                    if (ok) {
                        trText(appLanguage, "تم حفظ ملف جهات الاتصال ($finalFileName) بنجاح", "Saved contacts file ($finalFileName)")
                    } else {
                        trText(appLanguage, "تعذر حفظ الملف", "Unable to save file")
                    },
                    Toast.LENGTH_LONG
                ).show()
                if (ok) onActionCompleted()
            }
        }
    }

    // 1. Summary Card
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF0F766E).copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.TableChart,
                    contentDescription = null,
                    tint = Color(0xFF0F766E),
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tr("تصدير إلى Excel ومشاركة متعددة", "Export to Excel & Multi-App Share"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = tr(
                        "السجلات الجاهزة للتصدير: ${targetContacts.size} جهة اتصال",
                        "Contacts ready to export: ${targetContacts.size}"
                    ),
                    fontSize = 12.sp,
                    color = if (targetContacts.isNotEmpty()) MaterialTheme.colorScheme.primary else Color(0xFFF59E0B),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    // 2. Source Scope Filter (in ExportScreen)
    if (allowSourceSelection) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = tr("نطاق جهات الاتصال", "Contacts Scope"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val sources = listOf("الكل", "واتساب", "واتساب الأعمال", "مكالمة", "رسالة SMS")
                    sources.forEach { src ->
                        val isSelected = src == selectedSource
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedSource = src
                                if (!userEditedFileName) {
                                    fileNameInput = ExportManager.defaultBaseFileName(src)
                                }
                            },
                            label = {
                                Text(
                                    text = displaySourceLabel(src, appLanguage),
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            modifier = Modifier.testTag("export_scope_$src")
                        )
                    }
                }
            }
        }
    }

    // 2b. Interaction Date Range Filter
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = tr("تصفية حسب تاريخ التفاعل", "Filter by Interaction Date"),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContactDateFilter.entries.forEach { dateFilter ->
                    val isSelected = dateFilter == selectedDateFilter
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedDateFilter = dateFilter },
                        label = {
                            Text(
                                text = tr(dateFilter.labelAr, dateFilter.labelEn),
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("export_date_${dateFilter.key}")
                    )
                }
            }
        }
    }

    // 3. File Name Customization Card
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr("اسم ملف الحفظ", "Save File Name"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                IconButton(
                    onClick = {
                        userEditedFileName = false
                        fileNameInput = ExportManager.defaultBaseFileName(selectedSource)
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = tr("استعادة الاسم الافتراضي", "Reset default filename"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = fileNameInput,
                onValueChange = {
                    userEditedFileName = true
                    fileNameInput = it
                },
                placeholder = { Text(tr("مثال: عملاء_شهر_يناير", "e.g. January_Leads")) },
                singleLine = true,
                trailingIcon = {
                    if (fileNameInput.isNotEmpty()) {
                        IconButton(onClick = {
                            userEditedFileName = true
                            fileNameInput = ""
                        }) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = tr("مسح الاسم", "Clear name"))
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_filename_input"),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.background,
                    unfocusedContainerColor = MaterialTheme.colorScheme.background
                )
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
            ) {
                Text(
                    text = tr("سيتم الحفظ والمشاركة باسم: $finalFileName", "Output file: $finalFileName"),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }

    // 4. Format Picker Card (Excel XLSX default, CSV, vCard)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = tr("صيغة الملف", "Export Format"),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            ExportFormat.entries.forEach { format ->
                val isSelected = format == selectedFormat
                val accentColor = when (format) {
                    ExportFormat.XLSX -> Color(0xFF0F766E)
                    ExportFormat.CSV -> Color(0xFF2563EB)
                    ExportFormat.VCF -> Color(0xFF7C3AED)
                }
                val icon = when (format) {
                    ExportFormat.XLSX -> Icons.Default.TableChart
                    ExportFormat.CSV -> Icons.Default.Description
                    ExportFormat.VCF -> Icons.Default.ContactPage
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) accentColor.copy(alpha = 0.10f) else MaterialTheme.colorScheme.background,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) accentColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { selectedFormat = format }
                        .testTag("export_format_${format.extension}")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(accentColor.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr(format.labelAr, format.labelEn),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = tr(format.subtitleAr, format.subtitleEn),
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = tr("محدد", "Selected"),
                                tint = accentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // 5. Save Directly to Configured Folder or Device Storage via SAF
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = if (!exportFolderUri.isNullOrBlank() && !exportFolderLabel.isNullOrBlank()) {
                tr("مجلد الحفظ المحدد: $exportFolderLabel", "Configured folder: $exportFolderLabel")
            } else {
                tr("سيُطلب منك اختيار مكان الحفظ عند الضغط (يمكنك تثبيت مجلد من الإعدادات)", "You'll pick a folder on save (or set a default folder in Settings)")
            },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("export_destination_label")
        )
    }

    Button(
        onClick = {
            if (targetContacts.isEmpty()) {
                Toast.makeText(
                    context,
                    trText(appLanguage, "لا توجد جهات اتصال لتصديرها.", "No contacts available to export."),
                    Toast.LENGTH_SHORT
                ).show()
            } else if (!exportFolderUri.isNullOrBlank()) {
                isExporting = true
                viewModel.saveExportToConfiguredFolder(
                    contactsToExport = targetContacts,
                    fileName = fileNameInput,
                    format = selectedFormat
                ) { savedName ->
                    isExporting = false
                    if (savedName != null) {
                        val dest = exportFolderLabel.orEmpty().ifBlank { trText(appLanguage, "المجلد المحدد", "selected folder") }
                        Toast.makeText(
                            context,
                            trText(
                                appLanguage,
                                "تم حفظ الملف ($savedName) في المجلد: $dest",
                                "Saved ($savedName) to folder: $dest"
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                        onActionCompleted()
                    } else {
                        Toast.makeText(
                            context,
                            trText(
                                appLanguage,
                                "تعذر الوصول إلى المجلد المحدد؛ اختر مكان الحفظ يدوياً",
                                "Could not write to saved folder; choose a location manually"
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                        when (selectedFormat) {
                            ExportFormat.XLSX -> createXlsxLauncher.launch(finalFileName)
                            ExportFormat.CSV -> createCsvLauncher.launch(finalFileName)
                            ExportFormat.VCF -> createVcfLauncher.launch(finalFileName)
                        }
                    }
                }
            } else {
                when (selectedFormat) {
                    ExportFormat.XLSX -> createXlsxLauncher.launch(finalFileName)
                    ExportFormat.CSV -> createCsvLauncher.launch(finalFileName)
                    ExportFormat.VCF -> createVcfLauncher.launch(finalFileName)
                }
            }
        },
        enabled = !isExporting,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag("export_save_device_button"),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F766E))
    ) {
        if (isExporting) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(text = tr("جاري تجهيز الملف...", "Preparing file..."), fontWeight = FontWeight.Bold)
        } else {
            Icon(imageVector = Icons.Default.SaveAlt, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = tr(
                    "حفظ الملف في الجهاز (${selectedFormat.extension.uppercase()})",
                    "Save File to Device (${selectedFormat.extension.uppercase()})"
                ),
                fontWeight = FontWeight.Bold
            )
        }
    }

    if (!exportFolderUri.isNullOrBlank()) {
        OutlinedButton(
            onClick = {
                if (targetContacts.isEmpty()) {
                    Toast.makeText(
                        context,
                        trText(appLanguage, "لا توجد جهات اتصال لتصديرها.", "No contacts available to export."),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    when (selectedFormat) {
                        ExportFormat.XLSX -> createXlsxLauncher.launch(finalFileName)
                        ExportFormat.CSV -> createCsvLauncher.launch(finalFileName)
                        ExportFormat.VCF -> createVcfLauncher.launch(finalFileName)
                    }
                }
            },
            enabled = !isExporting,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("export_pick_other_location_button")
        ) {
            Text(
                text = tr("حفظ في مكان آخر لهذه المرة...", "Save to Another Location..."),
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
        }
    }

    // 6. Multi-App Direct Share Options (WhatsApp, WhatsApp Business, Telegram, Gmail, Quick Text, Other Apps)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = tr("خيارات المشاركة المباشرة", "Direct Share Options"),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            ShareChannelsGrid(
                context = context,
                appLanguage = appLanguage,
                isBusy = isExporting,
                enabled = true,
                onSelectChannel = { channel ->
                    if (targetContacts.isEmpty()) {
                        Toast.makeText(
                            context,
                            trText(appLanguage, "لا توجد جهات اتصال لتصديرها.", "No contacts available to export."),
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        isExporting = true
                        viewModel.shareExport(
                            activityContext = context,
                            contactsToExport = targetContacts,
                            fileName = fileNameInput,
                            format = selectedFormat,
                            channel = channel
                        ) { outcome ->
                            isExporting = false
                            handleShareOutcomeToast(context, appLanguage, outcome)
                            if (outcome is ShareOutcome.Launched) {
                                onActionCompleted()
                            }
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun ShareChannelsGrid(
    context: Context,
    appLanguage: AppLanguage,
    isBusy: Boolean,
    enabled: Boolean,
    onSelectChannel: (ShareChannel) -> Unit
) {
    val channels = listOf(
        Triple(ShareChannel.WHATSAPP, Icons.AutoMirrored.Filled.Chat, Color(0xFF10B981)),
        Triple(ShareChannel.WHATSAPP_BUSINESS, Icons.Default.Storefront, Color(0xFF0284C7)),
        Triple(ShareChannel.TELEGRAM, Icons.AutoMirrored.Filled.Send, Color(0xFF0EA5E9)),
        Triple(ShareChannel.GMAIL, Icons.Default.Email, Color(0xFFEF4444)),
        Triple(ShareChannel.WHATSAPP_TEXT, Icons.Default.Forum, Color(0xFF059669)),
        Triple(ShareChannel.SYSTEM_CHOOSER, Icons.Default.Share, Color(0xFF6366F1))
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        channels.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowItems.forEach { (channel, icon, tint) ->
                    val installed = remember(channel) {
                        ExportManager.isChannelInstalled(context, channel)
                    }
                    ShareOptionTile(
                        label = trText(appLanguage, channel.labelAr, channel.labelEn),
                        notInstalledLabel = trText(appLanguage, "غير مثبت", "Not installed"),
                        icon = icon,
                        tint = tint,
                        isInstalled = installed,
                        enabled = enabled && !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_channel_${channel.name.lowercase()}"),
                        onClick = { onSelectChannel(channel) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareOptionTile(
    label: String,
    notInstalledLabel: String,
    icon: ImageVector,
    tint: Color,
    isInstalled: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isInstalled) tint.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = tint.copy(alpha = if (isInstalled) 0.08f else 0.03f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        modifier = modifier.height(56.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isInstalled) tint else Color.Gray,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!isInstalled) {
                    Text(
                        text = notInstalledLabel,
                        fontSize = 9.sp,
                        color = Color.Gray
                    )
                }
            }
        }
    }
}

private fun handleShareOutcomeToast(
    context: Context,
    appLanguage: AppLanguage,
    outcome: ShareOutcome
) {
    when (outcome) {
        is ShareOutcome.Launched -> {
            // System / target app share UI opened directly
        }
        is ShareOutcome.TargetNotInstalled -> {
            Toast.makeText(
                context,
                trText(
                    appLanguage,
                    "تطبيق ${outcome.appName} غير مثبت على هذا الجهاز؛ يمكنك اختيار «تطبيقات أخرى».",
                    "${outcome.appName} is not installed on this device; choose Other Apps instead."
                ),
                Toast.LENGTH_LONG
            ).show()
        }
        ShareOutcome.EmptyContacts -> {
            Toast.makeText(
                context,
                trText(appLanguage, "لا توجد جهات اتصال لتصديرها.", "No contacts available to export."),
                Toast.LENGTH_SHORT
            ).show()
        }
        is ShareOutcome.Failed -> {
            Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
        }
    }
}
