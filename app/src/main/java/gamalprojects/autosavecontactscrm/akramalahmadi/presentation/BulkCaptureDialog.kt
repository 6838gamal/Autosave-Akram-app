package gamalprojects.autosavecontactscrm.akramalahmadi.presentation

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.WhatsAppMonitoringConfig

@Composable
fun BulkCaptureDialog(
    viewModel: CrmViewModel,
    onSaved: (saved: Int, skipped: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val candidates by viewModel.bulkImportCandidates.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBulkImporting.collectAsStateWithLifecycle()
    val sourceLabel by viewModel.bulkImportSourceLabel.collectAsStateWithLifecycle()
    val summaryMessage by viewModel.bulkImportSummaryMessage.collectAsStateWithLifecycle()
    val detectedFormat by viewModel.bulkImportDetectedFormat.collectAsStateWithLifecycle()
    val preserveOriginalNames by viewModel.bulkPreserveOriginalNames.collectAsStateWithLifecycle()

    var rawText by remember { mutableStateOf("") }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.parseBulkFile(uri, sourceLabel = sourceLabel)
        }
    }

    val selectedCount = remember(candidates) {
        candidates.count { it.isSelected && !it.isAlreadySaved }
    }
    val newCount = remember(candidates) {
        candidates.count { !it.isAlreadySaved }
    }

    val sourceOptions = remember {
        listOf(
            WhatsAppMonitoringConfig.SOURCE_WHATSAPP,
            WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS,
            "استيراد سريع"
        )
    }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("bulk_capture_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GroupAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "استيراد جهات الاتصال والرسائل",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "يدعم VCF (v2.1/3/4) • CSV • TSV • JSON • TXT • ZIP",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isBusy,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("bulk_capture_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "إغلاق"
                        )
                    }
                }

                // Source chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sourceOptions.forEach { option ->
                        FilterChip(
                            selected = sourceLabel == option,
                            onClick = { viewModel.setBulkImportSource(option) },
                            label = {
                                Text(
                                    text = option,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }

                // Action buttons: Paste Clipboard & Pick Exported Chat File
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clipText.isNotBlank()) {
                                rawText = clipText
                                viewModel.parseBulkText(clipText, sourceLabel = sourceLabel)
                            } else {
                                viewModel.setBulkImportNotice("الحافظة فارغة — انسخ رسالة أو قائمة أرقام من واتساب أولاً.")
                            }
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bulk_capture_paste_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "لصق الحافظة",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            filePickerLauncher.launch(
                                arrayOf(
                                    "text/x-vcard",
                                    "text/vcard",
                                    "text/csv",
                                    "text/tab-separated-values",
                                    "application/json",
                                    "text/plain",
                                    "application/zip",
                                    "*/*"
                                )
                            )
                        },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("bulk_capture_file_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Description,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ملف VCF/CSV",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                // Toggle: keep original contact names from VCF/CSV/JSON vs sequential app prefix
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "الاحتفاظ بالأسماء الأصلية من الملف",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (preserveOriginalNames) {
                                "يُحفظ كل عميل باسمه الموجود داخل ملف VCF/CSV/JSON"
                            } else {
                                "يُعاد تسمية الجميع تلقائياً بصيغة التطبيق (عميل 1، 2...)"
                            },
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preserveOriginalNames,
                        onCheckedChange = { viewModel.setBulkPreserveOriginalNames(it) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("bulk_capture_preserve_names_switch")
                    )
                }

                // Multi-line text input for manual paste or inspection
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("الصق نصاً أو قائمة أرقام هنا") },
                    placeholder = { Text("+967 777 123 456\n+966 50 123 4567") },
                    maxLines = 3,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bulk_capture_text_input")
                )

                Button(
                    onClick = { viewModel.parseBulkText(rawText, sourceLabel = sourceLabel) },
                    enabled = !isBusy && rawText.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("bulk_capture_extract_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "استخراج الأرقام من النص",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }

                if (!summaryMessage.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("bulk_capture_summary_banner")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = summaryMessage.orEmpty(),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (isBusy) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "جارٍ المعالجة...",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                if (candidates.isNotEmpty()) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = buildString {
                                if (!detectedFormat.isNullOrBlank()) append("[$detectedFormat] ")
                                append("المكتشف: ${candidates.size} (جديد: $newCount)")
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (newCount > 0) {
                            TextButton(
                                onClick = {
                                    val shouldSelectAll = selectedCount < newCount
                                    viewModel.setAllBulkCandidatesSelected(shouldSelectAll)
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = if (selectedCount < newCount) "تحديد الكل" else "إلغاء الكل",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(candidates, key = { it.normalizedPhone }) { item ->
                            val rowBorderColor = if (item.isAlreadySaved) {
                                MaterialTheme.colorScheme.outlineVariant
                            } else if (item.isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, rowBorderColor, RoundedCornerShape(10.dp))
                                    .clickable(enabled = !item.isAlreadySaved && !isBusy) {
                                        viewModel.toggleBulkCandidateSelection(item.normalizedPhone)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = item.isSelected && !item.isAlreadySaved,
                                    onCheckedChange = if (!item.isAlreadySaved && !isBusy) {
                                        { viewModel.toggleBulkCandidateSelection(item.normalizedPhone) }
                                    } else {
                                        null
                                    },
                                    enabled = !item.isAlreadySaved && !isBusy
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.phoneNumber,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            textDirection = TextDirection.Ltr
                                        )
                                    )
                                    if (!item.pushName.isNullOrBlank()) {
                                        Text(
                                            text = item.pushName,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Text(
                                    text = if (item.isAlreadySaved) "محفوظ" else "جديد",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (item.isAlreadySaved) Color(0xFF64748B) else Color(0xFF10B981),
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Button(
                        onClick = {
                            viewModel.saveSelectedBulkContacts { saved, skipped ->
                                onSaved(saved, skipped)
                            }
                        },
                        enabled = !isBusy && selectedCount > 0,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("bulk_capture_save_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "حفظ الأرقام المحددة ($selectedCount)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}
