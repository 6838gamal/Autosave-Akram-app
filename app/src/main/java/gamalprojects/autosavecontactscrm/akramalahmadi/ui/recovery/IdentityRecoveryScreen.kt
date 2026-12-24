@file:OptIn(ExperimentalMaterial3Api::class)

package gamalsolutions.gamalprojects.autosavecontactscrm.ui.recovery

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import gamalsolutions.gamalprojects.autosavecontactscrm.presentation.tr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun IdentityRecoveryScreen(
    viewModel: IdentityRecoveryViewModel = viewModel(),
    showTopBar: Boolean = true,
    onSuccess: (String) -> Unit,
    onSkip: () -> Unit = {}
) {
    BackHandler {
        viewModel.reset()
        onSkip()
    }

    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var recoveryCode by remember { mutableStateOf("") }
    var notifiedOldUserId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state) {
        when (val s = state) {
            is RecoveryState.Success -> {
                val oldId = s.response.oldUserId?.takeIf { it.isNotBlank() }
                if (oldId != null && notifiedOldUserId != oldId) {
                    notifiedOldUserId = oldId
                    onSuccess(oldId)
                }
            }
            else -> Unit
        }
    }

    val isBusy = state is RecoveryState.Loading || state is RecoveryState.Confirming
    val triggerSearch = {
        if (!isBusy && (email.isNotBlank() || phone.isNotBlank())) {
            recoveryCode = ""
            viewModel.searchOldIdentity(
                email = email.trim().takeIf { it.isNotBlank() },
                phone = phone.trim().takeIf { it.isNotBlank() }
            )
        }
    }

    val showStepOneForm = state !is RecoveryState.RequireRecoveryCode &&
        state !is RecoveryState.Confirming &&
        state !is RecoveryState.Success

    val contentBody: @Composable (Modifier) -> Unit = { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("identity_recovery_screen"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (showStepOneForm) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(18.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Restore,
                                    contentDescription = tr("استعادة الهوية", "Identity Recovery"),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("استعادة الحساب القديم", "Recover Previous Account"),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = tr(
                                        "الخطوة 1 من 2: أدخل البريد الإلكتروني أو رقم الجوال للتحقق من وجود حسابك في قاعدة البيانات.",
                                        "Step 1 of 2: Enter your email or phone number to verify your account exists in the database."
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        OutlinedTextField(
                            value = email,
                            onValueChange = {
                                email = it
                                if (state is RecoveryState.Error || state is RecoveryState.NotFound) {
                                    viewModel.reset()
                                }
                            },
                            label = { Text(tr("البريد الإلكتروني", "Email Address")) },
                            placeholder = { Text("user@example.com") },
                            leadingIcon = { Icon(Icons.Filled.AlternateEmail, contentDescription = null) },
                            trailingIcon = if (email.isNotBlank() && !isBusy) {
                                {
                                    IconButton(
                                        onClick = { email = "" },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = tr("مسح البريد", "Clear email")
                                        )
                                    }
                                }
                            } else null,
                            singleLine = true,
                            enabled = phone.isBlank() && !isBusy,
                            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("identity_recovery_email_input")
                        )

                        OutlinedTextField(
                            value = phone,
                            onValueChange = {
                                phone = it
                                if (state is RecoveryState.Error || state is RecoveryState.NotFound) {
                                    viewModel.reset()
                                }
                            },
                            label = { Text(tr("رقم الجوال", "Phone Number")) },
                            placeholder = { Text("+9677XXXXXXXX") },
                            leadingIcon = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null) },
                            trailingIcon = if (phone.isNotBlank() && !isBusy) {
                                {
                                    IconButton(
                                        onClick = { phone = "" },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = tr("مسح الرقم", "Clear phone")
                                        )
                                    }
                                }
                            } else null,
                            singleLine = true,
                            enabled = email.isBlank() && !isBusy,
                            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Phone,
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("identity_recovery_phone_input")
                        )

                        Button(
                            onClick = triggerSearch,
                            enabled = (email.isNotBlank() || phone.isNotBlank()) && !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("identity_recovery_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("التحقق من وجود الحساب", "Verify Account Existence"),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            when (val s = state) {
                is RecoveryState.Loading -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = tr("جارٍ التحقق من وجود الحساب في قاعدة البيانات...", "Checking database for your account..."),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                is RecoveryState.RequireRecoveryCode -> {
                    val maskedEmail = maskEmail(s.data.boundEmail ?: email.trim().takeIf { it.isNotBlank() })
                    val maskedPhone = maskPhone(s.data.boundPhone ?: phone.trim().takeIf { it.isNotBlank() })

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_recovery_code_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.VerifiedUser,
                                        contentDescription = tr("التحقق من كود الاستعادة", "Verify Recovery Code"),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr("الخطوة 2 من 2: تأكيد كود الاستعادة", "Step 2 of 2: Enter Recovery Code"),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = tr(
                                            "الحساب موجود في قاعدة البيانات. أدخل كود الاستعادة الخاص بك لإثبات الملكية.",
                                            "Your account was found in the database. Enter your recovery code to verify ownership."
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (!maskedEmail.isNullOrBlank()) {
                                        Text(
                                            text = tr("البريد المسجّل: $maskedEmail", "Registered Email: $maskedEmail"),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (!maskedPhone.isNullOrBlank()) {
                                        Text(
                                            text = tr("الجوال المسجّل: $maskedPhone", "Registered Phone: $maskedPhone"),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (!s.data.planLabel.isNullOrBlank()) {
                                        Text(
                                            text = tr("الباقة: ${s.data.planLabel}", "Plan: ${s.data.planLabel}"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = recoveryCode,
                                onValueChange = {
                                    recoveryCode = it.uppercase(Locale.US)
                                    if (s.codeError != null) {
                                        viewModel.clearCodeError()
                                    }
                                },
                                label = { Text(tr("كود الاستعادة", "Recovery Code")) },
                                placeholder = { Text("RCV-XXXX-XXXX") },
                                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                                trailingIcon = {
                                    if (recoveryCode.isNotBlank()) {
                                        IconButton(
                                            onClick = {
                                                recoveryCode = ""
                                                viewModel.clearCodeError()
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = tr("مسح الكود", "Clear code")
                                            )
                                        }
                                    } else {
                                        IconButton(
                                            onClick = {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                                                if (!clip.isNullOrBlank()) {
                                                    recoveryCode = clip.uppercase(Locale.US)
                                                    if (s.codeError != null) viewModel.clearCodeError()
                                                }
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.ContentPaste,
                                                contentDescription = tr("لصق الكود", "Paste code")
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                isError = s.codeError != null,
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    textDirection = TextDirection.Ltr
                                ),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Characters,
                                    keyboardType = KeyboardType.Ascii,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        if (recoveryCode.isNotBlank() && !isBusy) {
                                            viewModel.verifyCodeAndConfirmRecovery(recoveryCode)
                                        }
                                    }
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("identity_recovery_code_input")
                            )

                            Text(
                                text = tr(
                                    "المحاولات المتبقية: ${s.remainingAttempts}",
                                    "Remaining attempts: ${s.remainingAttempts}"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("identity_recovery_attempts_text")
                            )

                            if (!s.codeError.isNullOrBlank()) {
                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("identity_recovery_code_error")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ErrorOutline,
                                            contentDescription = tr("خطأ في الكود", "Invalid code"),
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = s.codeError,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = { viewModel.verifyCodeAndConfirmRecovery(recoveryCode) },
                                enabled = recoveryCode.isNotBlank() && !isBusy,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("identity_recovery_verify_code_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = tr("تحقق من كود الاستعادة واسترجاع الحساب", "Verify Code & Restore Account"),
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    recoveryCode = ""
                                    viewModel.reset()
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("identity_recovery_change_account_button")
                            ) {
                                Text(
                                    text = tr("تغيير البريد أو الجوال", "Change Email or Phone"),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                is RecoveryState.Confirming -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = tr("جارٍ مطابقة كود الاستعادة مع قاعدة البيانات...", "Verifying recovery code with database..."),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                is RecoveryState.NotFound -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
                                RoundedCornerShape(16.dp)
                            )
                            .testTag("identity_recovery_not_found_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = tr("غير موجود", "Not Found"),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = s.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                is RecoveryState.Error -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.4f),
                                RoundedCornerShape(16.dp)
                            )
                            .testTag("identity_recovery_error_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = tr("خطأ", "Error"),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = s.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                is RecoveryState.Success -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("identity_recovery_success_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = tr("تمت الاستعادة", "Restored"),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = s.response.message.ifBlank {
                                        tr("تمت استعادة حسابك بنجاح", "Account restored successfully")
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f)
                            )
                            Text(
                                text = tr(
                                    "معرفك القديم: ${s.response.oldUserId ?: "—"}",
                                    "Previous ID: ${s.response.oldUserId ?: "—"}"
                                ),
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = tr(
                                    "ينتهي في: ${formatRecoveryDate(s.response.subscriptionExpiresAt)}",
                                    "Expires at: ${formatRecoveryDate(s.response.subscriptionExpiresAt)}"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = tr(
                                    "المتبقي: ${s.response.remainingMinutes ?: 0} دقيقة",
                                    "Remaining: ${s.response.remainingMinutes ?: 0} min"
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                RecoveryState.Idle -> Unit
            }
        }
    }

    if (showTopBar) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = tr("استعادة الحساب", "Account Recovery"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                viewModel.reset()
                                onSkip()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("identity_recovery_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = tr("إغلاق", "Close")
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            contentBody(Modifier.padding(innerPadding))
        }
    } else {
        contentBody(Modifier)
    }
}

private fun maskEmail(raw: String?): String? {
    val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val atIdx = clean.indexOf('@')
    if (atIdx <= 0) return "***"
    val local = clean.substring(0, atIdx)
    val domain = clean.substring(atIdx)
    val visiblePrefix = if (local.length <= 2) local.take(1) else local.take(2)
    return "$visiblePrefix***$domain"
}

private fun maskPhone(raw: String?): String? {
    val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return if (clean.length <= 4) {
        "***${clean.takeLast(2)}"
    } else {
        "***${clean.takeLast(4)}"
    }
}

private fun formatRecoveryDate(rawEpoch: Long?): String {
    if (rawEpoch == null || rawEpoch <= 0L) return "—"
    val epochMs = if (rawEpoch < 1_000_000_000_000L) rawEpoch * 1000L else rawEpoch
    return try {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(epochMs))
    } catch (_: Exception) {
        "—"
    }
}
