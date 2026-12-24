@file:OptIn(ExperimentalMaterial3Api::class)

package gamalsolutions.gamalprojects.autosavecontactscrm.presentation

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gamalsolutions.gamalprojects.autosavecontactscrm.database.SubscriptionAuditLogEntity
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ReactivationResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.RestoreAccountResult
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.StorageCheckState
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.StorageIntegrityReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecoverySecretOneTimeDialog(
    secret: String,
    onConfirmSaved: () -> Unit
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    var copiedOnce by remember(secret) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("recovery_secret_one_time_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = tr("رمز الاستعادة", "Recovery Secret"),
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = tr("رمز الاستعادة الخاص بك (يُعرض مرة واحدة)", "Your Recovery Secret (Shown Once)"),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = tr(
                        "احفظ هذا الرمز في مكان آمن فوراً! لن يتم عرضه مرة أخرى، وستحتاجه لنقل اشتراكك عند تغيير الهاتف أو إعادة تثبيت التطبيق.",
                        "Save this recovery secret immediately! It will NOT be shown again and is required to restore your subscription on a new phone."
                    ),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Color(0xFFF59E0B),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectionContainer(modifier = Modifier.weight(1f)) {
                            Text(
                                text = secret,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary,
                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                modifier = Modifier.testTag("recovery_secret_value_text")
                            )
                        }
                        IconButton(
                            onClick = {
                                copyToClipboard(context, trText(appLanguage, "رمز الاستعادة", "Recovery Secret"), secret, appLanguage)
                                copiedOnce = true
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("copy_recovery_secret_button")
                        ) {
                            Icon(
                                imageVector = if (copiedOnce) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                contentDescription = tr("نسخ رمز الاستعادة", "Copy recovery secret"),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        if (!copiedOnce) {
                            copyToClipboard(context, trText(appLanguage, "رمز الاستعادة", "Recovery Secret"), secret, appLanguage)
                        }
                        onConfirmSaved()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("recovery_secret_confirm_button")
                ) {
                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr("تم حفظ الرمز — متابعة", "I Saved the Secret — Continue"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
fun ExistingAccountMigrationDialog(
    errorMessage: String?,
    isSubmitting: Boolean,
    onInputChanged: () -> Unit = {},
    onSubmit: (String) -> Unit
) {
    var accountInput by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("existing_user_migration_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = tr("حماية الاشتراك", "Protect Subscription"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = tr("أضف إيميلك/رقمك لحماية اشتراكك", "Add your email/phone to protect your subscription"),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = tr(
                        "لترقية أمان اشتراكك وتمكينك من استعادته عند تغيير الهاتف، يرجى ربط بريدك الإلكتروني أو رقم هاتفك الآن.",
                        "To upgrade your subscription security and enable cross-device recovery, please link your email or phone number now."
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.74f),
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = accountInput,
                    onValueChange = {
                        accountInput = it
                        if (!errorMessage.isNullOrBlank()) onInputChanged()
                    },
                    label = { Text(tr("البريد الإلكتروني أو رقم الهاتف", "Email or Phone Number")) },
                    placeholder = { Text("name@example.com / 9677XXXXXXXX") },
                    leadingIcon = { Icon(Icons.Filled.AlternateEmail, contentDescription = null) },
                    singleLine = true,
                    isError = !errorMessage.isNullOrBlank(),
                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        if (!isSubmitting) onSubmit(accountInput)
                    }),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("migration_account_input")
                )

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                            .testTag("migration_error_text")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = { onSubmit(accountInput) },
                    enabled = !isSubmitting && accountInput.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("migration_submit_button")
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = tr("ربط الحساب وإنشاء رمز الاستعادة", "Bind Account & Generate Secret"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
fun AccountRecoveryContactFormContent(
    tagPrefix: String,
    errorMessage: String?,
    isSubmitting: Boolean,
    onInputChanged: () -> Unit,
    onSubmit: (isEmailMode: Boolean, email: String, countryCode: String, phone: String) -> Unit
) {
    val appLanguage = LocalAppLanguage.current
    var isEmailMode by remember { mutableStateOf(false) }
    var emailInput by remember { mutableStateOf("") }
    var countryCodeInput by remember { mutableStateOf("+967") }
    var phoneInput by remember { mutableStateOf("") }
    var countryDropdownExpanded by remember { mutableStateOf(false) }

    val canSubmit = if (isEmailMode) {
        emailInput.isNotBlank()
    } else {
        countryCodeInput.isNotBlank() && phoneInput.isNotBlank()
    }

    val normalizedPreview = remember(isEmailMode, countryCodeInput, phoneInput) {
        if (isEmailMode) null
        else SubscriptionConstants.normalizePhoneWithCountryCodeOrNull(countryCodeInput, phoneInput)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = !isEmailMode,
            onClick = {
                if (isEmailMode) {
                    isEmailMode = false
                    if (!errorMessage.isNullOrBlank()) onInputChanged()
                }
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.PhoneAndroid,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    text = tr("جوال + مفتاح الدولة", "Mobile + Code"),
                    fontSize = 12.sp,
                    fontWeight = if (!isEmailMode) FontWeight.Bold else FontWeight.Normal
                )
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("${tagPrefix}_mode_phone")
        )
        FilterChip(
            selected = isEmailMode,
            onClick = {
                if (!isEmailMode) {
                    isEmailMode = true
                    if (!errorMessage.isNullOrBlank()) onInputChanged()
                }
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.AlternateEmail,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    text = tr("بريد إلكتروني", "Email"),
                    fontSize = 12.sp,
                    fontWeight = if (isEmailMode) FontWeight.Bold else FontWeight.Normal
                )
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("${tagPrefix}_mode_email")
        )
    }

    Spacer(modifier = Modifier.height(12.dp))

    if (isEmailMode) {
        OutlinedTextField(
            value = emailInput,
            onValueChange = {
                emailInput = it
                if (!errorMessage.isNullOrBlank()) onInputChanged()
            },
            label = { Text(tr("البريد الإلكتروني", "Email Address")) },
            placeholder = { Text("name@example.com") },
            leadingIcon = { Icon(Icons.Filled.AlternateEmail, contentDescription = null) },
            singleLine = true,
            isError = !errorMessage.isNullOrBlank(),
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = {
                if (!isSubmitting && canSubmit) {
                    onSubmit(true, emailInput, countryCodeInput, phoneInput)
                }
            }),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}_email_input")
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(modifier = Modifier.width(126.dp)) {
                OutlinedTextField(
                    value = countryCodeInput,
                    onValueChange = { raw ->
                        val cleaned = raw.filter { it.isDigit() || it == '+' }.take(5)
                        countryCodeInput = if (cleaned.isNotEmpty() && !cleaned.startsWith("+")) {
                            "+$cleaned"
                        } else {
                            cleaned
                        }
                        if (!errorMessage.isNullOrBlank()) onInputChanged()
                    },
                    label = { Text(tr("المفتاح", "Code"), fontSize = 11.sp) },
                    placeholder = { Text("+967") },
                    trailingIcon = {
                        IconButton(
                            onClick = { countryDropdownExpanded = true },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("${tagPrefix}_country_dropdown_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = tr("اختيار مفتاح الدولة", "Select country code")
                            )
                        }
                    },
                    singleLine = true,
                    isError = !errorMessage.isNullOrBlank(),
                    textStyle = LocalTextStyle.current.copy(
                        textDirection = TextDirection.Ltr,
                        fontWeight = FontWeight.Bold
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                        imeAction = ImeAction.Next
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${tagPrefix}_country_code_input")
                )

                DropdownMenu(
                    expanded = countryDropdownExpanded,
                    onDismissRequest = { countryDropdownExpanded = false },
                    modifier = Modifier.heightIn(max = 280.dp)
                ) {
                    SubscriptionConstants.COMMON_COUNTRY_CODES.forEach { entry ->
                        val countryName = if (appLanguage == AppLanguage.ARABIC) entry.nameAr else entry.nameEn
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${entry.dialCode}  •  $countryName",
                                    fontSize = 13.sp,
                                    fontWeight = if (countryCodeInput == entry.dialCode) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                countryCodeInput = entry.dialCode
                                countryDropdownExpanded = false
                                if (!errorMessage.isNullOrBlank()) onInputChanged()
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = phoneInput,
                onValueChange = { raw ->
                    phoneInput = raw.filter { it.isDigit() || it == ' ' }
                    if (!errorMessage.isNullOrBlank()) onInputChanged()
                },
                label = { Text(tr("رقم الجوال", "Mobile Number")) },
                placeholder = { Text("77XXXXXXX") },
                leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                singleLine = true,
                isError = !errorMessage.isNullOrBlank(),
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    if (!isSubmitting && canSubmit) {
                        onSubmit(false, emailInput, countryCodeInput, phoneInput)
                    }
                }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("${tagPrefix}_phone_input")
            )
        }

        if (normalizedPreview != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = tr("الرقم الكامل: $normalizedPreview", "Full number: $normalizedPreview"),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (!errorMessage.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .padding(10.dp)
                .testTag("${tagPrefix}_error_text")
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    Button(
        onClick = { onSubmit(isEmailMode, emailInput, countryCodeInput, phoneInput) },
        enabled = !isSubmitting && canSubmit,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("${tagPrefix}_save_button")
    ) {
        if (isSubmitting) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        } else {
            Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = tr("حفظ وتأمين الحساب", "Save & Secure Account"),
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
    }
}

@Composable
fun StartupRecoveryAccountDialog(
    errorMessage: String?,
    isSubmitting: Boolean,
    onInputChanged: () -> Unit,
    onSubmit: (isEmailMode: Boolean, email: String, countryCode: String, phone: String) -> Unit,
    onDismissForever: () -> Unit,
    showRecoveryAction: Boolean = false,
    onNavigateToRecovery: () -> Unit = {}
) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("startup_recovery_account_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = tr("تأمين الحساب", "Secure Account"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = tr("تأمين حسابك للاستعادة", "Secure Your Account for Recovery"),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = tr(
                        "أدخل بريدك الإلكتروني أو رقم جوالك مع مفتاح الدولة لحفظه محلياً وتأمين حسابك لتتمكن من استعادته في أي وقت عند تغيير الجهاز أو إعادة التثبيت.",
                        "Enter your email or mobile number with country code to save locally and secure your account for future recovery."
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f),
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                AccountRecoveryContactFormContent(
                    tagPrefix = "startup_account",
                    errorMessage = errorMessage,
                    isSubmitting = isSubmitting,
                    onInputChanged = onInputChanged,
                    onSubmit = onSubmit
                )

                if (showRecoveryAction) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onNavigateToRecovery,
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("startup_account_go_to_recovery_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr("استعادة الحساب برمز الاستعادة", "Recover Account with Secret"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onDismissForever,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("startup_account_dismiss_forever_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.VisibilityOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr("لا أريد رؤية هذه النافذة مرة أخرى", "Do not show this window again"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun AccountRecoveryContactSettingsCard(
    boundRecoveryContact: String?,
    startupPromptDismissed: Boolean,
    errorMessage: String?,
    isSubmitting: Boolean,
    onInputChanged: () -> Unit,
    onSubmit: (isEmailMode: Boolean, email: String, countryCode: String, phone: String) -> Unit,
    showRecoveryAction: Boolean = false,
    onNavigateToRecovery: () -> Unit = {},
    startupPromptDeferredOffline: Boolean = false
) {
    val isBound = !boundRecoveryContact.isNullOrBlank()
    val isEmailBound = boundRecoveryContact?.contains('@') == true

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(if (isBound) "settings_bound_contact_card" else "settings_bind_account_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            if (isBound) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isBound) Icons.Filled.Lock else Icons.Filled.Security,
                        contentDescription = null,
                        tint = if (isBound) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("بريد أو جوال تأمين الحساب", "Account Recovery Contact"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = if (isBound) {
                            tr(
                                "محفوظ محلياً ومؤمّن — مرئي وغير قابل للتعديل",
                                "Saved locally & secured — visible and read-only"
                            )
                        } else {
                            tr(
                                "أدخل بريدك الإلكتروني أو رقم جوالك مع مفتاح الدولة لتأمين الحساب واستعادته.",
                                "Enter your email or mobile number with country code to secure and recover your account."
                            )
                        },
                        fontSize = 11.sp,
                        color = if (isBound) MaterialTheme.colorScheme.primary else Color.Gray
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isBound) {
                val safeValue = boundRecoveryContact.orEmpty()
                OutlinedTextField(
                    value = safeValue,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = {
                        Text(
                            if (isEmailBound) tr("البريد الإلكتروني المحفوظ", "Saved Email")
                            else tr("رقم الجوال المحفوظ", "Saved Mobile Number")
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isEmailBound) Icons.Filled.AlternateEmail else Icons.Filled.Phone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = tr("غير قابل للتعديل", "Read-only"),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    textStyle = LocalTextStyle.current.copy(
                        textDirection = TextDirection.Ltr,
                        fontWeight = FontWeight.Bold
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_bound_contact_readonly")
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr(
                            "تم ربط هذا الحساب محلياً ولا يمكن تعديله لضمان أمان الاستعادة.",
                            "This contact is locked locally and cannot be modified for recovery security."
                        ),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                    )
                }
            } else {
                if (startupPromptDeferredOffline) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("settings_deferred_offline_notice_banner")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr(
                                "لا يوجد اتصال بالإنترنت حالياً — لم يُحفظ البريد أو الرقم محلياً بعد وسيتم التحقق والحفظ عند توفر الإنترنت.",
                                "No internet connection — email/phone is NOT saved locally yet and will be verified once online."
                            ),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                } else if (startupPromptDismissed) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("settings_dismissed_notice_banner")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr(
                                "قمت بإخفاء نافذة التذكير عند التشغيل. يمكنك إدخال البريد أو الجوال هنا الآن (سيصبح غير قابل للتعديل بعد الحفظ).",
                                "Startup prompt hidden. You can save your email or mobile here (locked once saved)."
                            ),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                AccountRecoveryContactFormContent(
                    tagPrefix = "settings_bind_account",
                    errorMessage = errorMessage,
                    isSubmitting = isSubmitting,
                    onInputChanged = onInputChanged,
                    onSubmit = onSubmit
                )

                if (showRecoveryAction) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onNavigateToRecovery,
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_bind_account_go_to_recovery_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr("استعادة الحساب برمز الاستعادة", "Recover Account with Secret"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SubscriptionDetailsScreen(
    subscriptionViewModel: SubscriptionViewModel,
    onOpenRecovery: (() -> Unit)? = null,
    onOpenIdentityRecovery: (() -> Unit)? = null,
    onNavigateBack: () -> Unit
) {
    BackHandler { onNavigateBack() }
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val identitySnapshot by subscriptionViewModel.identitySnapshot.collectAsStateWithLifecycle()
    val profile by subscriptionViewModel.currentProfile.collectAsStateWithLifecycle()
    val activeSub by subscriptionViewModel.activeSubscription.collectAsStateWithLifecycle()
    val freeState by subscriptionViewModel.freeAccessState.collectAsStateWithLifecycle()
    val auditLogs by subscriptionViewModel.auditHistory.collectAsStateWithLifecycle()
    val nowMillis by subscriptionViewModel.nowMillis.collectAsStateWithLifecycle()
    val isCheckingStorage by subscriptionViewModel.isCheckingStorageIntegrity.collectAsStateWithLifecycle()
    val storageReport by subscriptionViewModel.storageIntegrityReport.collectAsStateWithLifecycle()

    val dateFormatter = remember(appLanguage) {
        SimpleDateFormat(
            "yyyy/MM/dd HH:mm",
            if (appLanguage == AppLanguage.ARABIC) Locale("ar") else Locale.ENGLISH
        )
    }

    val statusText = when (profile?.accountStatus) {
        SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED -> tr("موقوف مؤقتاً بانتظار المراجعة", "Suspended Pending Review")
        SubscriptionConstants.ACCOUNT_STATUS_EXPIRED -> tr("منتهي الصلاحية", "Expired")
        SubscriptionConstants.ACCOUNT_STATUS_ACTIVE -> if (activeSub != null && !activeSub!!.isExpired(nowMillis)) {
            tr("فعّال", "Active")
        } else {
            tr("الخطة المجانية", "Free Tier")
        }
        else -> tr("الخطة المجانية", "Free Tier")
    }

    val statusColor = when (profile?.accountStatus) {
        SubscriptionConstants.ACCOUNT_STATUS_SUSPENDED -> Color(0xFFF59E0B)
        SubscriptionConstants.ACCOUNT_STATUS_EXPIRED -> Color(0xFFEF4444)
        else -> if (activeSub != null) Color(0xFF10B981) else MaterialTheme.colorScheme.primary
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("subscription_details_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("ملخص الحساب والاشتراك", "Account & Subscription Summary"),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp
                            )
                        }
                        Surface(
                            color = statusColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = statusText,
                                color = statusColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = Color.Gray.copy(alpha = 0.15f))
                    Spacer(modifier = Modifier.height(10.dp))

                    val displayUserId = identitySnapshot.userId.trim()
                        .ifBlank { profile?.userId.orEmpty().trim() }
                    if (displayUserId.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .testTag("details_user_id_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr("معرف المستخدم:", "User ID:"),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                    )
                                    Text(
                                        text = displayUserId,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary,
                                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                        modifier = Modifier.testTag("details_user_id_text")
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("User ID", displayUserId))
                                        Toast.makeText(
                                            context,
                                            trText(appLanguage, "تم نسخ معرف المستخدم: $displayUserId", "Copied User ID: $displayUserId"),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("details_copy_user_id_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = tr("نسخ معرف المستخدم", "Copy user ID"),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    val displayAccountId = profile?.accountId?.trim()?.takeIf {
                        it.isNotBlank() &&
                            !it.equals(SubscriptionConstants.ACCOUNT_TYPE_PENDING, ignoreCase = true) &&
                            !it.startsWith("USR-", ignoreCase = true)
                    }
                    DetailRow(
                        label = tr("معرف الحساب المرتبط:", "Bound Account:"),
                        value = displayAccountId ?: tr("غير مربوط", "Unbound"),
                        monospace = displayAccountId != null
                    )
                    DetailRow(
                        label = tr("نوع الربط:", "Binding Type:"),
                        value = when (profile?.accountType) {
                            SubscriptionConstants.ACCOUNT_TYPE_EMAIL -> tr("بريد إلكتروني", "Email")
                            SubscriptionConstants.ACCOUNT_TYPE_PHONE -> tr("رقم هاتف", "Phone")
                            SubscriptionConstants.ACCOUNT_TYPE_BOTH -> tr("بريد وهاتف", "Email & Phone")
                            else -> tr("بانتظار الربط (pending)", "Pending")
                        }
                    )
                    DetailRow(
                        label = tr("كود التفعيل:", "Active Code:"),
                        value = activeSub?.code ?: profile?.activeCode ?: tr("لا يوجد", "None"),
                        monospace = true
                    )
                    DetailRow(
                        label = tr("تاريخ البدء:", "Started At:"),
                        value = (activeSub?.activatedAt ?: profile?.subscriptionStartedAt)?.let {
                            dateFormatter.format(Date(it))
                        } ?: tr("غير متوفر", "N/A")
                    )
                    DetailRow(
                        label = tr("تاريخ الانتهاء:", "Expires At:"),
                        value = (activeSub?.expiresAt ?: profile?.subscriptionExpiresAt)?.let {
                            dateFormatter.format(Date(it))
                        } ?: tr("غير محدد", "N/A")
                    )
                    DetailRow(
                        label = tr("المدة المستغرقة:", "Elapsed Duration:"),
                        value = formatElapsedDuration(
                            activeSub?.activatedAt ?: profile?.subscriptionStartedAt,
                            nowMillis
                        )
                    )
                    val remainingLabel = (activeSub?.expiresAt ?: profile?.subscriptionExpiresAt)?.let { exp ->
                        formatRemainingDuration(exp, false, nowMillis)
                    } ?: tr(
                        "${freeState.remainingContacts} جهة اتصال مجانية متبقية",
                        "${freeState.remainingContacts} free contacts remaining"
                    )
                    DetailRow(
                        label = tr("الوقت / الرصيد المتبقي:", "Remaining:"),
                        value = remainingLabel
                    )
                    DetailRow(
                        label = tr("عدد مرات الاستعادة:", "Restore Count:"),
                        value = "${profile?.restoreCount ?: 0}"
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (onOpenRecovery != null) {
                            Button(
                                onClick = onOpenRecovery,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("details_open_recovery_button")
                            ) {
                                Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(tr("استعادة الحساب", "Recover Account"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                subscriptionViewModel.backupDatabaseNow { files ->
                                    val msg = if (files.isNotEmpty()) {
                                        trText(
                                            appLanguage,
                                            "تم أخذ نسخة احتياطية كاملة (${files.size} ملفات)",
                                            "Database backup saved (${files.size} files)"
                                        )
                                    } else {
                                        trText(appLanguage, "تعذر إنشاء النسخة الاحتياطية", "Backup failed")
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("details_backup_db_button")
                        ) {
                            Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr("نسخ احتياطي DB", "Backup DB"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { subscriptionViewModel.verifyStorageIntegrity() },
                        enabled = !isCheckingStorage,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("details_verify_storage_button")
                    ) {
                        if (isCheckingStorage) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("جاري فحص سلامة التخزين...", "Verifying Storage..."),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(Icons.AutoMirrored.Filled.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("التحقق من سلامة التخزين (محلي + الخادم)", "Verify Storage Integrity (Local + Server)"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (onOpenIdentityRecovery != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onOpenIdentityRecovery,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("details_open_identity_recovery_button")
                        ) {
                            Icon(Icons.Filled.ManageAccounts, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("استعادة الهوية بعد الفورمات", "Recover Identity After Format"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        storageReport?.let { report ->
            item {
                StorageIntegrityReportCard(
                    report = report,
                    dateFormatter = dateFormatter
                )
            }
        }

        item {
            Text(
                text = tr("سجل أحداث الحساب (آخر 20 حدثاً)", "Account Audit Timeline (Last 20 Events)"),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (auditLogs.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = tr("لا توجد أحداث مسجلة لهذا الحساب بعد.", "No audit events recorded for this account yet."),
                        fontSize = 13.sp,
                        color = Color.Gray,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(auditLogs, key = { it.id }) { event ->
                AuditEventRowCard(event = event, dateFormatter = dateFormatter)
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, monospace: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 12.sp, color = Color.Gray)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun StorageIntegrityReportCard(
    report: StorageIntegrityReport,
    dateFormatter: SimpleDateFormat
) {
    val headerColor = when {
        !report.overallHealthy -> Color(0xFFEF4444)
        report.items.any { it.state == StorageCheckState.WARNING } -> Color(0xFFF59E0B)
        else -> Color(0xFF10B981)
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, headerColor.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
            .testTag("storage_integrity_report_card")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (report.overallHealthy) Icons.Filled.VerifiedUser else Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = headerColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr("تقرير فحص سلامة التخزين", "Storage Integrity Report"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                }
                Text(
                    text = dateFormatter.format(Date(report.checkedAtMillis)),
                    fontSize = 10.sp,
                    color = Color.Gray
                )
            }

            HorizontalDivider(color = Color.Gray.copy(alpha = 0.15f))

            report.items.forEach { item ->
                val (badgeColor, icon) = when (item.state) {
                    StorageCheckState.VERIFIED -> Color(0xFF10B981) to Icons.Filled.CheckCircle
                    StorageCheckState.WARNING -> Color(0xFFF59E0B) to Icons.Filled.WarningAmber
                    StorageCheckState.FAILED -> Color(0xFFEF4444) to Icons.Filled.ErrorOutline
                    StorageCheckState.UNAVAILABLE -> Color.Gray to Icons.Filled.CloudOff
                }
                Surface(
                    color = badgeColor.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tr("محلياً: ${item.localSummary}", "Local: ${item.localSummary}"),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                            )
                            Text(
                                text = tr("الخادم: ${item.remoteSummary}", "Server: ${item.remoteSummary}"),
                                fontSize = 11.sp,
                                color = badgeColor,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            report.serverDiagnosticSummary?.takeIf { it.isNotBlank() }?.let { diag ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("storage_integrity_diagnostic_box")
                ) {
                    SelectionContainer {
                        Text(
                            text = diag,
                            fontSize = 10.sp,
                            lineHeight = 15.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditEventRowCard(
    event: SubscriptionAuditLogEntity,
    dateFormatter: SimpleDateFormat
) {
    val type = event.eventType.ifBlank { event.status }
    val (title, color) = when (type) {
        "CODE_ACTIVATED" -> tr("تفعيل كود اشتراك", "Code Activated") to Color(0xFF10B981)
        "ACCOUNT_CREATED" -> tr("إنشاء وربط الحساب", "Account Bound") to Color(0xFF059669)
        "SUBSCRIPTION_EXPIRED" -> tr("انتهاء الاشتراك", "Subscription Expired") to Color(0xFFEF4444)
        "RESTORE_SUCCESS" -> tr("استعادة حساب ناجحة", "Account Restored") to Color(0xFF3B82F6)
        "RESTORE_FAILED" -> tr("فشل محاولة استعادة", "Restore Failed") to Color(0xFFEF4444)
        "RESTORE_ALREADY_ACTIVE" -> tr("التحقق من سلامة الحساب", "Account Active Check") to Color(0xFF10B981)
        "ACCOUNT_SUSPENDED" -> tr("إيقاف مؤقت للمراجعة", "Suspended for Review") to Color(0xFFF59E0B)
        "ACCOUNT_REACTIVATED" -> tr("إعادة تفعيل الحساب", "Account Reactivated") to Color(0xFF10B981)
        "CLOCK_TAMPERING" -> tr("تحذير تلاعب بالوقت", "Clock Tamper Detected") to Color(0xFFDC2626)
        "NETWORK_CHANGED" -> tr("تغيير اتصال الشبكة", "Network Changed") to Color(0xFF6366F1)
        else -> type to MaterialTheme.colorScheme.secondary
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("audit_event_item_${event.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = color.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = title,
                        color = color,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = dateFormatter.format(Date(event.timestamp)),
                    fontSize = 11.sp,
                    color = Color.Gray
                )
            }
            val cleanMessage = sanitizeAuditMessageForDisplay(event.message)
            if (cleanMessage.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = cleanMessage,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun sanitizeAuditMessageForDisplay(raw: String): String {
    if (raw.isBlank()) return ""
    var text = raw
        .replace(Regex("""\s*\(المرتبط:[^)]*\)"""), "")
        .replace(Regex("""\s*\(المسجل:[^)]*\)"""), "")
        .replace(Regex("""\s*\(androidId\)""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\bUSR-[A-Za-z0-9_-]+\b"""), "")
        .replace(Regex("""\bboundUserId\b|\buserId\b|\bandroidId\b""", RegexOption.IGNORE_CASE), "الحساب")
        .replace(Regex("""\b\d{1,3}(?:\.\d{1,3}){3}\b"""), "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()
    return text
}

/*
 * تم تعليق شاشة استعادة الحساب المستقلة التي كانت تعتمد على إدخال كود الاستعادة RCV فقط،
 * بعد استبدالها بشاشة الاستعادة ذات الخطوتين (التحقق عبر البريد/الجوال ثم كود الاستعادة) في IdentityRecoveryScreen.
 *
@Composable
fun AccountRecoveryScreen(
    subscriptionViewModel: SubscriptionViewModel,
    canNavigateBack: Boolean = true,
    onBack: () -> Unit,
    onReactivated: () -> Unit = onBack
) {
    ...
}
*/
