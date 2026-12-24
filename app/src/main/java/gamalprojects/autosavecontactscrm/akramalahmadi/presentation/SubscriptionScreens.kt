@file:OptIn(ExperimentalMaterial3Api::class)

package gamalsolutions.gamalprojects.autosavecontactscrm.presentation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.ActiveSubscriptionInfo
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.DbConnectionStatus
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.FreeAccessState
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionPlanTier
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository

internal fun localizedPlanTitle(info: ActiveSubscriptionInfo, language: AppLanguage): String {
    val customLabel = info.label.trim()
    val genericDefaults = setOf("باقة شهر واحد", "باقة 5 أشهر", "باقة 12 شهراً", "اشتراك محدد المدة")
    if (language == AppLanguage.ARABIC) {
        if (customLabel.isBlank() || (customLabel in genericDefaults && info.planTier != SubscriptionPlanTier.TIMED)) {
            return info.planTier.displayTitle
        }
        return customLabel
    }
    if (customLabel.isNotBlank() && customLabel !in genericDefaults) {
        return customLabel
    }
    return when (info.planTier) {
        SubscriptionPlanTier.ONE_MONTH -> "1-Month Plan"
        SubscriptionPlanTier.FIVE_MONTHS -> "5-Month Plan"
        SubscriptionPlanTier.TWELVE_MONTHS -> "12-Month Plan"
        else -> customLabel.takeIf { it.isNotBlank() && it != "اشتراك محدد المدة" } ?: "Timed Plan"
    }
}

@Composable
fun SubscriptionGateScreen(
    subscriptionViewModel: SubscriptionViewModel,
    canNavigateBack: Boolean = false,
    onNavigateBack: (() -> Unit)? = null,
    onOpenRecovery: (() -> Unit)? = null,
    onOpenIdentityRecovery: (() -> Unit)? = null,
    onUnlocked: () -> Unit
) {
    // Strictly prevent Back button from returning to the app when locked (e.g. after 100 contacts or expired code)
    BackHandler(enabled = true) {
        if (canNavigateBack) {
            onNavigateBack?.invoke()
        }
    }

    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val haptic = LocalHapticFeedback.current

    val snapshot by subscriptionViewModel.identitySnapshot.collectAsStateWithLifecycle()
    val currentProfile by subscriptionViewModel.currentProfile.collectAsStateWithLifecycle()
    val isAccountSuspended by subscriptionViewModel.isAccountSuspended.collectAsStateWithLifecycle()
    val isRefreshing by subscriptionViewModel.isRefreshingIdentity.collectAsStateWithLifecycle()
    val isVerifying by subscriptionViewModel.isVerifying.collectAsStateWithLifecycle()
    val isSubmittingReview by subscriptionViewModel.isSubmittingReview.collectAsStateWithLifecycle()
    val gateError by subscriptionViewModel.gateError.collectAsStateWithLifecycle()
    val reviewNotice by subscriptionViewModel.reviewNotice.collectAsStateWithLifecycle()
    val isConnectionError by subscriptionViewModel.isConnectionError.collectAsStateWithLifecycle()
    val freeAccessState by subscriptionViewModel.freeAccessState.collectAsStateWithLifecycle()
    val dbStatus by subscriptionViewModel.dbConnectionStatus.collectAsStateWithLifecycle()
    val activeSubscription by subscriptionViewModel.activeSubscription.collectAsStateWithLifecycle()
    val nowMillis by subscriptionViewModel.nowMillis.collectAsStateWithLifecycle()

    val validActiveSub = activeSubscription?.takeIf {
        !it.isExpired(nowMillis) && !it.isQuotaReached()
    }
    val needsAccountBinding = currentProfile == null ||
        currentProfile?.accountType == gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants.ACCOUNT_TYPE_PENDING ||
        currentProfile?.accountId.isNullOrBlank()

    var codeInput by remember { mutableStateOf("") }
    var accountInput by remember { mutableStateOf("") }

    DisposableEffect(canNavigateBack) {
        onDispose {
            if (canNavigateBack) {
                subscriptionViewModel.clearGateError()
            }
        }
    }

    LaunchedEffect(gateError) {
        if (!gateError.isNullOrBlank()) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val syncAccountAction = {
        subscriptionViewModel.syncConnectionAndUserData(
            accountInput = accountInput,
            onAutoUnlocked = {
                Toast.makeText(
                    context,
                    trText(appLanguage, "تم العثور على اشتراكك وتفعيله بنجاح!", "Subscription synced & activated successfully!"),
                    Toast.LENGTH_SHORT
                ).show()
                onUnlocked()
            }
        )
    }

    val submitAction = {
        if (codeInput.isBlank() && accountInput.isNotBlank()) {
            syncAccountAction()
        } else {
            subscriptionViewModel.submitSubscriptionCode(
                code = codeInput,
                accountInput = accountInput,
                requireAccountBinding = needsAccountBinding
            ) {
                Toast.makeText(
                    context,
                    trText(appLanguage, "تم تفعيل الاشتراك بنجاح!", "Subscription activated successfully!"),
                    Toast.LENGTH_SHORT
                ).show()
                onUnlocked()
            }
        }
    }

    val adminPhoneDisplay = SubscriptionRepository.ADMIN_PHONE_DISPLAY
    val adminPhoneDigits = SubscriptionRepository.ADMIN_PHONE_DIGITS

    val openWhatsAppSupport = {
        val currentUserId = snapshot.userId.trim()
        val message = buildString {
            appendLine("مرحباً، أرغب في تفعيل الاشتراك أو الاستفسار في تطبيق AutoSave Contacts CRM.")
            if (currentUserId.isNotBlank()) {
                appendLine("• معرف المستخدم: $currentUserId")
            }
        }.trim()
        val waUri = Uri.parse("https://wa.me/$adminPhoneDigits?text=${Uri.encode(message)}")
        val waIntent = Intent(Intent.ACTION_VIEW, waUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(waIntent)
        } catch (_: Exception) {
            copyToClipboard(context, trText(appLanguage, "رقم الإدارة", "Admin Phone"), adminPhoneDisplay, appLanguage)
            Toast.makeText(
                context,
                trText(appLanguage, "تم نسخ رقم الإدارة: $adminPhoneDisplay", "Copied admin phone: $adminPhoneDisplay"),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val dialAdminPhone = {
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:+$adminPhoneDigits")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(dialIntent)
        } catch (_: Exception) {
            copyToClipboard(context, trText(appLanguage, "رقم الإدارة", "Admin Phone"), adminPhoneDisplay, appLanguage)
        }
    }

    val contactOwnerAction = {
        openWhatsAppSupport()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (canNavigateBack && onNavigateBack != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    TextButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("subscription_gate_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = tr("العودة للتطبيق", "Back to App"),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(tr("العودة للتطبيق", "Back to App"), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }

            // Security Shield Hero
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
                            )
                        )
                    )
                    .border(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(24.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = "بوابة الاشتراك",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = if (validActiveSub != null) {
                    tr("أنت بالفعل مشترك", "Already Subscribed")
                } else {
                    tr("تفعيل اشتراك التطبيق", "Activate Subscription")
                },
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            val activeTierTitle = validActiveSub?.let { localizedPlanTitle(it, appLanguage) }.orEmpty()
            Text(
                text = when {
                    validActiveSub != null ->
                        tr(
                            "اشتراكك الحالي فعّال ($activeTierTitle) ولا يلزم إدخال أي كود طالما الاشتراك ساري المفعول.",
                            "Your current subscription ($activeTierTitle) is active and valid."
                        )
                    freeAccessState.isExhausted ->
                        tr(
                            "وصلت إلى الحد المجاني (${freeAccessState.usedContacts} / ${freeAccessState.limit} جهة اتصال). أدخل كود الاشتراك المعتمد من لوحة التحكم للمتابعة.",
                            "You reached the free limit (${freeAccessState.usedContacts} / ${freeAccessState.limit} contacts). Enter an activation code from the dashboard to continue."
                        )
                    else ->
                        tr(
                            "أنت حالياً على الخطة المجانية المحدودة (${freeAccessState.usedContacts} / ${freeAccessState.limit} • متبقي ${freeAccessState.remainingContacts} جهة اتصال). لتفعيل باقتك أدخل كود الاشتراك من لوحة التحكم.",
                            "You are on the free tier (${freeAccessState.usedContacts} / ${freeAccessState.limit} • ${freeAccessState.remainingContacts} remaining). Enter a subscription code from the dashboard to upgrade."
                        )
                },
                fontSize = 12.sp,
                color = when {
                    validActiveSub != null -> Color(0xFF10B981)
                    freeAccessState.isExhausted -> Color(0xFFEF4444)
                    freeAccessState.usedContacts >= (freeAccessState.limit * 0.7f) -> Color(0xFFF59E0B)
                    else -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f)
                },
                fontWeight = if (validActiveSub != null || freeAccessState.isExhausted) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Prominent Direct Contact Highlight Banner (+967774440982) above fold
            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.5.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(16.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.SupportAgent,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("للتفعيل أو الاستفسار تواصل مع الإدارة", "Contact Support for Activation"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = adminPhoneDisplay,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                        modifier = Modifier.testTag("prominent_admin_phone_banner")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = openWhatsAppSupport,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("banner_whatsapp_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr("واتساب", "WhatsApp"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = dialAdminPhone,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("banner_call_button")
                        ) {
                            Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr("اتصال", "Call"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { copyToClipboard(context, trText(appLanguage, "رقم الإدارة", "Admin Phone"), adminPhoneDisplay, appLanguage) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(42.dp)
                                .testTag("banner_copy_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = tr("نسخ الرقم", "Copy number"), modifier = Modifier.size(16.dp))
                        }
                    }

                    if (snapshot.userId.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .testTag("gate_user_id_card")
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
                                        text = tr("معرف المستخدم", "User ID"),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                    )
                                    Text(
                                        text = snapshot.userId,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.primary,
                                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                        modifier = Modifier.testTag("gate_user_id_text")
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyToClipboard(
                                            context,
                                            trText(appLanguage, "معرف المستخدم", "User ID"),
                                            snapshot.userId,
                                            appLanguage
                                        )
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("gate_copy_user_id_button")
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
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            ServerConnectionBadgeCard(
                dbStatus = dbStatus,
                isBusy = isRefreshing || isVerifying,
                onRetrySync = {
                    subscriptionViewModel.syncConnectionAndUserData(
                        accountInput = accountInput,
                        onAutoUnlocked = {
                            Toast.makeText(
                                context,
                                trText(appLanguage, "تم تفعيل اشتراكك بنجاح!", "Subscription activated successfully!"),
                                Toast.LENGTH_SHORT
                            ).show()
                            onUnlocked()
                        }
                    )
                }
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (validActiveSub != null) {
                AlreadySubscribedCountdownCard(
                    info = validActiveSub,
                    nowMillis = nowMillis,
                    onContinueClick = {
                        if (onNavigateBack != null && canNavigateBack) {
                            onNavigateBack()
                        } else {
                            onUnlocked()
                        }
                    }
                )
            } else {
                FreeTierSensitivityCard(freeState = freeAccessState)

                Spacer(modifier = Modifier.height(12.dp))

                // Code Entry Card (shown ONLY when no active valid subscription exists)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    if (isAccountSuspended) {
                        Surface(
                            color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                                .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                .testTag("gate_account_suspended_banner")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = tr(
                                        "حسابك موقوف مؤقتاً بانتظار تأكيد الاستعادة من الإدارة عبر واتساب.",
                                        "Your account is temporarily suspended pending WhatsApp recovery verification."
                                    ),
                                    color = Color(0xFFF59E0B),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(
                                    onClick = {
                                        if (onOpenRecovery != null) {
                                            onOpenRecovery()
                                        } else {
                                            val remainingMins = currentProfile?.subscriptionExpiresAt?.let {
                                                ((it - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
                                            } ?: currentProfile?.remainingMinutes ?: 0L
                                            val waPayload = gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants.buildWhatsAppMessage(
                                                accountId = currentProfile?.accountId ?: snapshot.userId,
                                                accountType = currentProfile?.accountType ?: gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants.ACCOUNT_TYPE_PENDING,
                                                oldUserId = currentProfile?.userId ?: snapshot.userId,
                                                newUserId = snapshot.userId,
                                                deviceModel = snapshot.deviceModel,
                                                requestedAtMillis = currentProfile?.restoreRequestedAt ?: System.currentTimeMillis(),
                                                remainingMinutes = remainingMins
                                            )
                                            gamalsolutions.gamalprojects.autosavecontactscrm.managers.SubscriptionConstants.openWhatsApp(
                                                context = context,
                                                message = waPayload
                                            )
                                        }
                                    },
                                    modifier = Modifier.testTag("gate_suspended_open_recovery_button")
                                ) {
                                    Text(
                                        text = tr("مراسلة الدعم عبر واتساب للتأكيد", "Message WhatsApp Support to Verify"),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    if (needsAccountBinding) {
                        Text(
                            text = tr("البريد الإلكتروني أو رقم الهاتف (لحفظ واستعادة الاشتراك)", "Email or Phone Number (Required for Recovery)"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        val accountFieldHasError = !gateError.isNullOrBlank() && (
                            gateError!!.contains("البريد") ||
                                gateError!!.contains("الإيميل") ||
                                gateError!!.contains("الهاتف") ||
                                gateError!!.contains("الرقم") ||
                                gateError!!.contains("الحساب") ||
                                gateError!!.contains("قاعدة البيانات")
                            )
                        OutlinedTextField(
                            value = accountInput,
                            onValueChange = {
                                accountInput = it
                                if (gateError != null) subscriptionViewModel.clearGateError()
                            },
                            placeholder = {
                                Text(
                                    text = "name@example.com / 9677XXXXXXXX",
                                    fontSize = 12.sp,
                                    style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.AlternateEmail,
                                    contentDescription = null,
                                    tint = if (accountFieldHasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                            },
                            singleLine = true,
                            isError = accountFieldHasError,
                            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Next
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("activation_account_input")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = syncAccountAction,
                            enabled = !isRefreshing && !isVerifying && !isSubmittingReview && accountInput.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("sync_account_db_button")
                        ) {
                            Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr(
                                    "مزامنة والتحقق من الحساب في قاعدة البيانات",
                                    "Sync & Verify Account in Database"
                                ),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    } else if (!currentProfile?.accountId.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = tr(
                                        "مربوط بالحساب: ${currentProfile?.accountId}",
                                        "Bound account: ${currentProfile?.accountId}"
                                    ),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Text(
                        text = tr("كود الاشتراك", "Subscription Code"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = {
                            codeInput = it.uppercase()
                            if (gateError != null) subscriptionViewModel.clearGateError()
                        },
                        placeholder = {
                            Text(
                                text = tr("أدخل كود الاشتراك الخاص بك", "Enter your subscription code"),
                                fontSize = 12.sp,
                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.VpnKey,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (codeInput.isNotEmpty()) {
                                    IconButton(onClick = {
                                        codeInput = ""
                                        subscriptionViewModel.clearGateError()
                                    }) {
                                        Icon(Icons.Filled.Clear, contentDescription = tr("مسح", "Clear"))
                                    }
                                } else {
                                    IconButton(onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                                        if (!clip.isNullOrBlank()) {
                                            codeInput = clip.uppercase()
                                            subscriptionViewModel.clearGateError()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                trText(appLanguage, "الحافظة فارغة", "Clipboard is empty"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }) {
                                        Icon(Icons.Filled.ContentPaste, contentDescription = tr("لصق الكود", "Paste code"))
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        isError = !gateError.isNullOrBlank(),
                        textStyle = LocalTextStyle.current.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            textDirection = TextDirection.Ltr
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitAction() }),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("subscription_code_input")
                    )

                    AnimatedVisibility(
                        visible = !gateError.isNullOrBlank(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        val alertColor = if (isConnectionError) Color(0xFFF59E0B) else Color(0xFFEF4444)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(alertColor.copy(alpha = 0.14f))
                                .border(1.dp, alertColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(12.dp)
                                .testTag("gate_error_banner")
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (isConnectionError) Icons.Filled.CloudOff else Icons.Filled.ErrorOutline,
                                    contentDescription = "تنبيه",
                                    tint = alertColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = gateError.orEmpty(),
                                    color = alertColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 17.sp
                                )
                            }
                            if (isConnectionError) {
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = contactOwnerAction,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("contact_owner_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SupportAgent,
                                        contentDescription = null,
                                        tint = alertColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = tr("التواصل مع صاحب المشروع", "Contact App Owner"),
                                        color = alertColor,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = submitAction,
                        enabled = !isVerifying && !isSubmittingReview,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("activate_subscription_button")
                    ) {
                        if (isVerifying) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(tr("جاري التحقق...", "Verifying..."), fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Filled.LockOpen, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("تفعيل والدخول للتطبيق", "Activate & Continue"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { subscriptionViewModel.requestCodeReview(codeInput, accountInput) },
                        enabled = !isVerifying && !isSubmittingReview,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("request_review_button")
                    ) {
                        if (isSubmittingReview) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(tr("جاري إرسال طلب المراجعة...", "Submitting review request..."), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Filled.RateReview, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("طلب مراجعة وتفعيل الاشتراك", "Request Review & Activation"),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (onOpenRecovery != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(
                            onClick = onOpenRecovery,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("gate_open_recovery_button")
                        ) {
                            Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("استعادة الحساب (لدي رمز RCV)", "Recover Account (Have RCV Secret)"),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (onOpenIdentityRecovery != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onOpenIdentityRecovery,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("gate_open_identity_recovery_button")
                        ) {
                            Icon(Icons.Filled.ManageAccounts, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("استعادة الهوية بعد الفورمات (بالإيميل أو الجوال)", "Recover Identity (Email / Phone)"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = !reviewNotice.isNullOrBlank(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF10B981).copy(alpha = 0.14f))
                                .border(1.dp, Color(0xFF10B981).copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.MarkEmailRead,
                                    contentDescription = tr("طلب مراجعة", "Review Request"),
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = reviewNotice.orEmpty(),
                                    color = Color(0xFF10B981),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 17.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(
                                onClick = {
                                    subscriptionViewModel.syncConnectionAndUserData(
                                        accountInput = accountInput,
                                        onAutoUnlocked = {
                                            Toast.makeText(
                                                context,
                                                trText(appLanguage, "تم اعتماد اشتراكك والدخول بنجاح!", "Subscription approved!"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            onUnlocked()
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("check_approval_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(tr("فحص حالة الموافقة الآن", "Check Approval Status"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Admin Support & Contact Card (+967774440982)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SupportAgent,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr("التواصل مع الإدارة للتفعيل أو الاستفسار", "Contact Admin for Activation"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = tr(
                            "لطلب كود التفعيل، تجديد الاشتراك، أو لأي استفسار يمكنكم التواصل مباشرة مع الإدارة على الرقم:",
                            "To request an activation code, renew your plan, or ask questions, contact support directly:"
                        ),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                        lineHeight = 16.sp
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = adminPhoneDisplay,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.primary,
                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                modifier = Modifier.testTag("admin_support_phone_text")
                            )
                            IconButton(
                                onClick = {
                                    copyToClipboard(context, trText(appLanguage, "رقم الإدارة", "Admin Phone"), adminPhoneDisplay, appLanguage)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("copy_admin_phone_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = tr("نسخ رقم الإدارة", "Copy admin phone"),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = openWhatsAppSupport,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("whatsapp_admin_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr("واتساب الإدارة", "WhatsApp Admin"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = dialAdminPhone,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("call_admin_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Call,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr("اتصال هاتفي", "Phone Call"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = tr("التواصل المباشر مع المطور (قابل للنسخ والتحويل):", "Direct Developer Contact (Copyable & Portable):"),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                            .testTag("gate_developer_contact_box")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Email,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    SelectionContainer {
                                        Text(
                                            text = DeveloperContactInfo.EMAIL,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                            modifier = Modifier.testTag("gate_developer_email_text")
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        DeveloperContactInfo.copyValue(
                                            context = context,
                                            label = trText(appLanguage, "البريد الإلكتروني", "Email"),
                                            value = DeveloperContactInfo.EMAIL,
                                            language = appLanguage
                                        )
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = tr("نسخ البريد", "Copy email"),
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        DeveloperContactInfo.openEmailClient(context, appLanguage)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = tr("إرسال بريد", "Send email"),
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.14f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    tint = Color(0xFF10B981),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    SelectionContainer {
                                        Text(
                                            text = DeveloperContactInfo.WHATSAPP_USERNAME,
                                            fontSize = 13.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF10B981),
                                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                            modifier = Modifier.testTag("gate_developer_whatsapp_text")
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        DeveloperContactInfo.copyValue(
                                            context = context,
                                            label = trText(appLanguage, "مستخدم الواتساب", "WhatsApp Username"),
                                            value = DeveloperContactInfo.WHATSAPP_USERNAME,
                                            language = appLanguage
                                        )
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = tr("نسخ مستخدم الواتساب", "Copy WhatsApp username"),
                                        tint = Color(0xFF10B981),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        DeveloperContactInfo.openWhatsAppHandle(context, appLanguage)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = tr("فتح واتساب", "Open WhatsApp"),
                                        tint = Color(0xFF10B981),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ServerConnectionBadgeCard(
    dbStatus: DbConnectionStatus,
    isBusy: Boolean,
    onRetrySync: () -> Unit
) {
    val (bgColor, accentColor, icon, title, subtitle) = when (dbStatus) {
        is DbConnectionStatus.Checking -> Tuple5(
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
            MaterialTheme.colorScheme.secondary,
            Icons.Filled.Sync,
            tr("حالة الاتصال: جاري التحقق...", "Connection: Checking..."),
            null
        )
        is DbConnectionStatus.Connected -> Tuple5(
            Color(0xFF10B981).copy(alpha = 0.10f),
            Color(0xFF10B981),
            Icons.Filled.CloudDone,
            tr("حالة الاتصال: متصل", "Connection: Connected"),
            null
        )
        is DbConnectionStatus.Disconnected,
        is DbConnectionStatus.NotConfigured -> Tuple5(
            Color(0xFFF59E0B).copy(alpha = 0.12f),
            Color(0xFFF59E0B),
            Icons.Filled.CloudOff,
            tr("حالة الاتصال: غير متصل", "Connection: Offline"),
            tr(
                "تواصل مع الإدارة لمراجعة الأمر (${SubscriptionRepository.ADMIN_PHONE_DISPLAY})",
                "Contact support for assistance (${SubscriptionRepository.ADMIN_PHONE_DISPLAY})"
            )
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = bgColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .testTag("server_connection_status_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dbStatus is DbConnectionStatus.Checking || isBusy) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                        lineHeight = 14.sp
                    )
                }
            }
            IconButton(
                onClick = onRetrySync,
                enabled = !isBusy,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("retry_server_sync_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = tr("تحديث الاتصال", "Refresh connection"),
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private data class Tuple5<A, B, C, D, E>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E
)

@Composable
fun UsageAccountingBreakdownRow(
    currentlySaved: Int,
    deleted: Int,
    effectiveUsed: Int,
    limit: Int?,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        UsageBreakdownCell(
            label = tr("المحفوظ حالياً", "Saved Now"),
            value = "$currentlySaved",
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        UsageBreakdownCell(
            label = tr("المحذوف (محسوب)", "Deleted (Counted)"),
            value = "$deleted",
            color = if (deleted > 0) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
            modifier = Modifier.weight(1f)
        )
        UsageBreakdownCell(
            label = tr("المحسوب فعلياً", "Total Used"),
            value = if (limit != null && limit > 0) "$effectiveUsed/$limit" else "$effectiveUsed",
            color = accentColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun UsageBreakdownCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = color.copy(alpha = 0.08f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.border(1.dp, color.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace,
                color = color
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}

@Composable
fun FreeTierSensitivityCard(freeState: FreeAccessState) {
    val progress = (freeState.usedContacts.toFloat() / freeState.limit.toFloat()).coerceIn(0f, 1f)
    val accentColor = when {
        freeState.isExhausted -> Color(0xFFEF4444)
        freeState.usedContacts >= (freeState.limit * 0.9f) -> Color(0xFFEF4444)
        freeState.usedContacts >= (freeState.limit * 0.7f) -> Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.primary
    }
    val statusHeadline = when {
        freeState.isExhausted -> tr("نفد الحد المجاني بالكامل (100 / 100)", "Free Tier Limit Exhausted (100 / 100)")
        freeState.usedContacts >= (freeState.limit * 0.9f) ->
            tr(
                "تحذير حرج: متبقي ${freeState.remainingContacts} جهة اتصال فقط!",
                "Critical Warning: Only ${freeState.remainingContacts} free contacts remaining!"
            )
        freeState.usedContacts >= (freeState.limit * 0.7f) ->
            tr(
                "تنبيه: اقتربت من نهاية الرصيد المجاني (متبقي ${freeState.remainingContacts})",
                "Notice: Approaching free limit (${freeState.remainingContacts} remaining)"
            )
        else -> tr(
            "الخطة المجانية المحدودة: متبقي ${freeState.remainingContacts} من أصل ${freeState.limit}",
            "Free Tier: ${freeState.remainingContacts} of ${freeState.limit} remaining"
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = accentColor.copy(alpha = 0.08f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.2.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .testTag("free_tier_sensitivity_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (freeState.isExhausted) Icons.Filled.Lock else Icons.Filled.HourglassBottom,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = statusHeadline,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
                Text(
                    text = "${freeState.usedContacts}/${freeState.limit}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                    color = accentColor
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = accentColor,
                trackColor = accentColor.copy(alpha = 0.16f)
            )
            if (freeState.deletedContacts > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                UsageAccountingBreakdownRow(
                    currentlySaved = freeState.currentlySavedContacts,
                    deleted = freeState.deletedContacts,
                    effectiveUsed = freeState.usedContacts,
                    limit = freeState.limit,
                    accentColor = accentColor,
                    modifier = Modifier.testTag("free_tier_usage_breakdown")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (freeState.deletedContacts > 0) {
                    tr(
                        "المتاح في الوضع المجاني حتى ${freeState.limit} جهة اتصال فقط، وتُحتسب الأرقام المحذوفة والمصدّرة ضمن الاستهلاك الفعلي لمنع تجاوز الحد.",
                        "The free plan covers up to ${freeState.limit} contacts; deleted or exported numbers remain counted toward usage."
                    )
                } else {
                    tr(
                        "المتاح في الوضع المجاني حتى ${freeState.limit} جهة اتصال فقط، وبعدها يلزم إدخال كود اشتراك فعّال حسب الباقات المتوفرة في لوحة التحكم.",
                        "The free plan includes up to ${freeState.limit} contacts. Activate an active subscription plan from the dashboard afterwards."
                    )
                },
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                lineHeight = 14.sp
            )
        }
    }
}

@Composable
fun AlreadySubscribedCountdownCard(
    info: ActiveSubscriptionInfo,
    nowMillis: Long,
    onContinueClick: () -> Unit
) {
    val appLanguage = LocalAppLanguage.current
    val accentColor = resolveUrgencyColor(info.expiresAt, nowMillis)
    val parts = computeCountdownParts(info.expiresAt, nowMillis)
    val planTitle = localizedPlanTitle(info, appLanguage)
    val expiryFormatted = remember(info.expiresAt, appLanguage) {
        info.expiresAt?.let {
            java.text.SimpleDateFormat(
                "yyyy/MM/dd - HH:mm",
                if (appLanguage == AppLanguage.ARABIC) java.util.Locale("ar") else java.util.Locale.ENGLISH
            ).format(java.util.Date(it))
        } ?: trText(appLanguage, "غير محدد", "Unspecified")
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, Color(0xFF10B981).copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .testTag("already_subscribed_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Verified,
                        contentDescription = tr("أنت بالفعل مشترك", "Already Subscribed"),
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr("أنت بالفعل مشترك", "Already Subscribed"),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF10B981)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (info.isTrial) {
                        Surface(
                            color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = tr("تجريبي", "Trial"),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF59E0B),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        color = Color(0xFF10B981).copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = planTitle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF10B981),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = tr(
                    "حالة الكود سارية ولا حاجة لإدخال أي كود جديد. فيما يلي العداد التنازلي للمدة المتبقية قبل انتهاء الاشتراك:",
                    "Your subscription is active. Here is your remaining time countdown:"
                ),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            CountdownSegmentsRow(parts = parts, accentColor = accentColor)

            Spacer(modifier = Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { info.remainingProgress(nowMillis) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = accentColor,
                trackColor = accentColor.copy(alpha = 0.15f)
            )

            Spacer(modifier = Modifier.height(12.dp))

            IdentityInfoRow(
                label = tr("تاريخ انتهاء الاشتراك", "Expires On"),
                value = expiryFormatted,
                isMonospace = false
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.Gray.copy(alpha = 0.15f))
            IdentityInfoRow(
                label = tr("المدة المستغرقة", "Elapsed Duration"),
                value = formatElapsedDuration(info.activatedAt, nowMillis),
                isMonospace = false
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.Gray.copy(alpha = 0.15f))
            IdentityInfoRow(
                label = tr("الباقة / الكود", "Plan / Code"),
                value = "$planTitle (${info.code})",
                isMonospace = false
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.Gray.copy(alpha = 0.15f))
            val max = info.maxContacts
            IdentityInfoRow(
                label = if (info.deletedContacts > 0) tr("الاستهلاك الفعلي للعملاء", "Effective Usage") else tr("العملاء المحفوظون", "Saved Contacts"),
                value = if (max != null && max > 0) {
                    tr("${info.usedContacts} / $max (متبقي ${info.remainingContacts()})", "${info.usedContacts} / $max (${info.remainingContacts()} left)")
                } else {
                    tr("${info.usedContacts} محفوظ", "${info.usedContacts} saved")
                },
                isMonospace = false
            )
            if (info.deletedContacts > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                UsageAccountingBreakdownRow(
                    currentlySaved = info.currentlySavedContacts,
                    deleted = info.deletedContacts,
                    effectiveUsed = info.usedContacts,
                    limit = max?.takeIf { it > 0 },
                    accentColor = Color(0xFF10B981),
                    modifier = Modifier.testTag("subscribed_gate_usage_breakdown")
                )
            }

            val urgencyBanner = resolveUrgencyMessage(info.expiresAt, nowMillis, appLanguage)
            if (urgencyBanner != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = accentColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = urgencyBanner,
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onContinueClick,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("already_subscribed_continue_button")
            ) {
                Icon(Icons.Filled.Dashboard, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(tr("العودة إلى لوحة التحكم", "Back to Dashboard"), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
fun FreeUsageStatusCard(
    freeState: FreeAccessState,
    onActivateCodeClick: () -> Unit
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val adminPhoneDisplay = SubscriptionRepository.ADMIN_PHONE_DISPLAY
    val adminPhoneDigits = SubscriptionRepository.ADMIN_PHONE_DIGITS
    val progress = (freeState.usedContacts.toFloat() / freeState.limit.toFloat()).coerceIn(0f, 1f)
    val accentColor = when {
        freeState.isExhausted -> Color(0xFFEF4444)
        freeState.usedContacts >= (freeState.limit * 0.9f) -> Color(0xFFEF4444)
        freeState.usedContacts >= (freeState.limit * 0.7f) -> Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.primary
    }
    val isWarningTier = freeState.usedContacts >= (freeState.limit * 0.7f)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.2.dp,
                color = accentColor.copy(alpha = if (isWarningTier) 0.6f else 0.3f),
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isWarningTier) Icons.Filled.Warning else Icons.Filled.HourglassTop,
                            contentDescription = null,
                            tint = accentColor
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = tr("حساب مجاني محدود (غير مشترك)", "Free Limited Account"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = tr(
                                "الحد الأقصى المجاني ${freeState.limit} جهة اتصال (حسب إعدادات لوحة التحكم)",
                                "Free tier up to ${freeState.limit} contacts (configured from dashboard)"
                            ),
                            fontSize = 11.sp,
                            color = if (isWarningTier) accentColor else Color.Gray
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = tr("الاستهلاك الفعلي المجاني:", "Free Tier Usage:"), fontSize = 12.sp, color = Color.Gray)
                Text(
                    text = tr(
                        "${freeState.usedContacts} / ${freeState.limit} (متبقي ${freeState.remainingContacts})",
                        "${freeState.usedContacts} / ${freeState.limit} (${freeState.remainingContacts} left)"
                    ),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = accentColor,
                trackColor = accentColor.copy(alpha = 0.14f)
            )
            if (freeState.deletedContacts > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                UsageAccountingBreakdownRow(
                    currentlySaved = freeState.currentlySavedContacts,
                    deleted = freeState.deletedContacts,
                    effectiveUsed = freeState.usedContacts,
                    limit = freeState.limit,
                    accentColor = accentColor,
                    modifier = Modifier.testTag("free_dashboard_usage_breakdown")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = tr(
                        "يتم احتساب الأرقام المحذوفة والمصدّرة ضمن الاستهلاك الفعلي لمنع تجاوز الحد (${freeState.limit}).",
                        "Deleted and exported numbers remain counted toward your quota (${freeState.limit})."
                    ),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f),
                    lineHeight = 14.sp
                )
            }
            if (isWarningTier) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (freeState.isExhausted) {
                        tr(
                            "انتهى الحد المجاني تماماً! يرجى تفعيل كود اشتراك فعّال للاستمرار.",
                            "Free quota reached! Activate a valid subscription code to continue."
                        )
                    } else {
                        tr(
                            "تنبيه: أوشك الرصيد المجاني على النفاد — متبقي ${freeState.remainingContacts} جهة اتصال فقط قبل القفل.",
                            "Warning: Only ${freeState.remainingContacts} free contacts remaining before lock."
                        )
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = onActivateCodeClick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("direct_activate_subscription_button")
            ) {
                Icon(Icons.Filled.VpnKey, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = tr("مباشرة التفعيل والاشتراك", "Activate Subscription"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = Color.Gray.copy(alpha = 0.15f))
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("للحصول على كود اشتراك أو الاستفسار:", "For activation codes or support:"),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                    Text(
                        text = adminPhoneDisplay,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.primary,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                        modifier = Modifier.testTag("free_card_admin_phone")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            val waUri = Uri.parse("https://wa.me/$adminPhoneDigits")
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, waUri).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                })
                            } catch (_: Exception) {
                                copyToClipboard(context, trText(appLanguage, "رقم الإدارة", "Admin Phone"), adminPhoneDisplay, appLanguage)
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = tr("واتساب الإدارة", "WhatsApp Admin"), tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(
                        onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:+$adminPhoneDigits")).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                })
                            } catch (_: Exception) {
                                copyToClipboard(context, trText(appLanguage, "رقم الإدارة", "Admin Phone"), adminPhoneDisplay, appLanguage)
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = tr("اتصال بالإدارة", "Call Admin"), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun SubscriptionStatusCard(
    info: ActiveSubscriptionInfo?,
    nowMillis: Long
) {
    if (info == null) return
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val adminPhoneDisplay = SubscriptionRepository.ADMIN_PHONE_DISPLAY
    val accentColor = resolveUrgencyColor(info.expiresAt, nowMillis)
    val parts = computeCountdownParts(info.expiresAt, nowMillis)
    val urgencyBanner = resolveUrgencyMessage(info.expiresAt, nowMillis, appLanguage)
    val planTitle = localizedPlanTitle(info, appLanguage)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF10B981).copy(alpha = 0.4f), RoundedCornerShape(18.dp))
            .testTag("active_subscription_status_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF10B981).copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = null,
                            tint = Color(0xFF10B981)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = tr("أنت بالفعل مشترك", "Active Subscription"),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = Color(0xFF10B981)
                        )
                        Text(
                            text = "$planTitle • ${info.code}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (info.isTrial) {
                        Surface(
                            color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = tr("تجريبي", "Trial"),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF59E0B),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        color = Color(0xFF10B981).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = tr("الكود ساري", "Valid"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF10B981),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = tr("المدة المتبقية قبل انتهاء الاشتراك:", "Time remaining:"),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            CountdownSegmentsRow(parts = parts, accentColor = accentColor)

            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { info.remainingProgress(nowMillis) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = accentColor,
                trackColor = accentColor.copy(alpha = 0.14f)
            )

            if (urgencyBanner != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = accentColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = urgencyBanner,
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = Color.Gray.copy(alpha = 0.15f))
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (info.deletedContacts > 0) tr("الاستهلاك الفعلي:", "Effective Usage:") else tr("حفظ العملاء:", "Saved Contacts:"),
                    fontSize = 12.sp,
                    color = Color.Gray
                )
                val max = info.maxContacts
                Text(
                    text = if (max != null && max > 0) {
                        tr("${info.usedContacts} / $max جهة اتصال", "${info.usedContacts} / $max contacts")
                    } else {
                        tr("فعّال خلال مدة الاشتراك (${info.usedContacts} محفوظ)", "Active (${info.usedContacts} saved)")
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (max != null && max > 0 && info.usedContacts >= (max * 0.9)) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurface
                )
            }
            if (info.deletedContacts > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                UsageAccountingBreakdownRow(
                    currentlySaved = info.currentlySavedContacts,
                    deleted = info.deletedContacts,
                    effectiveUsed = info.usedContacts,
                    limit = info.maxContacts?.takeIf { it > 0 },
                    accentColor = accentColor,
                    modifier = Modifier.testTag("subscribed_dashboard_usage_breakdown")
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tr(
                        "يشمل المحفوظ حالياً + المحذوف والمصدّر بعد الحفظ",
                        "Includes currently saved + deleted/exported records"
                    ),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = tr("نوع الباقة:", "Plan Tier:"), fontSize = 12.sp, color = Color.Gray)
                Text(
                    text = planTitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            val expiryFormatted = remember(info.expiresAt, appLanguage) {
                info.expiresAt?.let {
                    java.text.SimpleDateFormat(
                        "yyyy/MM/dd - HH:mm",
                        if (appLanguage == AppLanguage.ARABIC) java.util.Locale("ar") else java.util.Locale.ENGLISH
                    ).format(java.util.Date(it))
                } ?: trText(appLanguage, "غير محدد", "Unspecified")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = tr("ينتهي في:", "Expires on:"), fontSize = 12.sp, color = Color.Gray)
                Text(
                    text = expiryFormatted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = tr("المدة المستغرقة:", "Elapsed:"), fontSize = 12.sp, color = Color.Gray)
                Text(
                    text = formatElapsedDuration(info.activatedAt, nowMillis),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = Color.Gray.copy(alpha = 0.15f))
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = tr("دعم الإدارة:", "Admin Support:"), fontSize = 12.sp, color = Color.Gray)
                TextButton(
                    onClick = { copyToClipboard(context, trText(appLanguage, "رقم الإدارة", "Admin Phone"), adminPhoneDisplay, appLanguage) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = adminPhoneDisplay,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                    )
                }
            }
        }
    }
}

data class CountdownParts(
    val days: Long,
    val hours: Long,
    val minutes: Long,
    val seconds: Long,
    val isExpired: Boolean
)

fun computeCountdownParts(expiresAt: Long?, now: Long): CountdownParts {
    if (expiresAt == null) return CountdownParts(0, 0, 0, 0, true)
    val diff = expiresAt - now
    if (diff <= 0L) return CountdownParts(0, 0, 0, 0, true)
    val totalSeconds = diff / 1000L
    val days = totalSeconds / 86_400L
    val hours = (totalSeconds % 86_400L) / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return CountdownParts(days, hours, minutes, seconds, false)
}

@Composable
private fun CountdownSegmentsRow(parts: CountdownParts, accentColor: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("subscription_countdown_timer"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CountdownUnitBox(value = parts.days, unit = tr("يوم", "Days"), accentColor = accentColor, modifier = Modifier.weight(1f))
        CountdownUnitBox(value = parts.hours, unit = tr("ساعة", "Hrs"), accentColor = accentColor, modifier = Modifier.weight(1f))
        CountdownUnitBox(value = parts.minutes, unit = tr("دقيقة", "Min"), accentColor = accentColor, modifier = Modifier.weight(1f))
        CountdownUnitBox(value = parts.seconds, unit = tr("ثانية", "Sec"), accentColor = accentColor, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CountdownUnitBox(
    value: Long,
    unit: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = accentColor.copy(alpha = 0.11f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value.toString().padStart(2, '0'),
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace,
                color = accentColor
            )
            Text(
                text = unit,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            )
        }
    }
}

private fun resolveUrgencyColor(expiresAt: Long?, now: Long): Color {
    if (expiresAt == null) return Color(0xFFEF4444)
    val diffHours = (expiresAt - now) / 3_600_000L
    return when {
        diffHours <= 24L -> Color(0xFFEF4444)
        diffHours <= 24L * 7L -> Color(0xFFF59E0B)
        else -> Color(0xFF10B981)
    }
}

private fun resolveUrgencyMessage(
    expiresAt: Long?,
    now: Long,
    language: AppLanguage = AppLanguage.systemDefault()
): String? {
    if (expiresAt == null) return trText(language, "انتهت مدة الاشتراك الحالية.", "Current subscription has expired.")
    val diff = expiresAt - now
    if (diff <= 0L) return trText(language, "انتهت مدة الاشتراك الحالية.", "Current subscription has expired.")
    val hours = diff / 3_600_000L
    return when {
        hours <= 24L -> trText(
            language,
            "تنبيه عاجل: تبقّى أقل من 24 ساعة على انتهاء الاشتراك!",
            "Urgent: Less than 24 hours left on your subscription!"
        )
        hours <= 24L * 7L -> trText(
            language,
            "تنبيه: اشتراكك ينتهي خلال أقل من 7 أيام. بادر بالتجديد قبل التوقف.",
            "Reminder: Your subscription expires in under 7 days."
        )
        else -> null
    }
}

@Composable
private fun IdentityInfoRow(
    label: String,
    value: String,
    isMonospace: Boolean,
    onCopy: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 12.sp, color = Color.Gray)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = if (isMonospace) FontFamily.Monospace else FontFamily.Default,
                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
            )
            if (onCopy != null) {
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(onClick = onCopy, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = tr("نسخ $label", "Copy $label"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

fun copyToClipboard(
    context: Context,
    label: String,
    text: String,
    language: AppLanguage = AppLanguage.systemDefault()
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(
        context,
        trText(language, "تم نسخ $label", "Copied $label"),
        Toast.LENGTH_SHORT
    ).show()
}

fun formatRemainingDuration(expiresAt: Long?, isLifetime: Boolean, now: Long): String {
    if (expiresAt == null) return "غير محدد - يرجى مراجعة الإدارة"
    val parts = computeCountdownParts(expiresAt, now)
    if (parts.isExpired) return "منتهي الصلاحية"
    return when {
        parts.days > 0 -> "${parts.days} يوم و ${parts.hours} ساعة و ${parts.minutes} دقيقة"
        parts.hours > 0 -> "${parts.hours} ساعة و ${parts.minutes} دقيقة و ${parts.seconds} ثانية"
        else -> "${parts.minutes} دقيقة و ${parts.seconds} ثانية"
    }
}

fun formatElapsedDuration(activatedAt: Long?, now: Long): String {
    if (activatedAt == null || activatedAt <= 0L) return "غير متوفر"
    val diff = (now - activatedAt).coerceAtLeast(0L)
    val totalSeconds = diff / 1000L
    val days = totalSeconds / 86_400L
    val hours = (totalSeconds % 86_400L) / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        days > 0 -> "$days يوم و $hours ساعة و $minutes دقيقة"
        hours > 0 -> "$hours ساعة و $minutes دقيقة و $seconds ثانية"
        else -> "$minutes دقيقة و $seconds ثانية"
    }
}
