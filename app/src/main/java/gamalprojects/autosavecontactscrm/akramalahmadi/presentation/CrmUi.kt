@file:OptIn(ExperimentalMaterial3Api::class)

package gamalprojects.autosavecontactscrm.akramalahmadi.presentation

import androidx.compose.material3.ExperimentalMaterial3Api
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gamalprojects.autosavecontactscrm.akramalahmadi.BuildConfig
import gamalprojects.autosavecontactscrm.akramalahmadi.R
import gamalprojects.autosavecontactscrm.akramalahmadi.database.Contact
import gamalprojects.autosavecontactscrm.akramalahmadi.database.LogEntry
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.AppPreferences
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.ExistingContactsNamingMode
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.PermissionManager
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SavedContactsRenameScope
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.SubscriptionConstants
import gamalprojects.autosavecontactscrm.akramalahmadi.managers.WhatsAppMonitoringConfig
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.RenameMismatchedResult
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.RenameMismatchedStatus
import gamalprojects.autosavecontactscrm.akramalahmadi.ui.recovery.IdentityRecoveryScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun AutoSaveCrmApp(
    viewModel: CrmViewModel,
    subscriptionViewModel: SubscriptionViewModel = viewModel()
) {
    val darkTheme by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val hasAppAccess by subscriptionViewModel.hasAppAccess.collectAsStateWithLifecycle()
    val layoutDirection = if (appLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalAppLanguage provides appLanguage
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) {
                darkColorScheme(
                    primary = Color(0xFF10B981), // Emerald/Success
                    secondary = Color(0xFF3B82F6), // Azure Blue
                    tertiary = Color(0xFFF59E0B), // Golden accent
                    background = Color(0xFF0F172A), // Dark slate
                    surface = Color(0xFF1E293B), // Card slate
                    onPrimary = Color.White,
                    onBackground = Color(0xFFF1F5F9),
                    onSurface = Color(0xFFF1F5F9)
                )
            } else {
                lightColorScheme(
                    primary = Color(0xFF059669),
                    secondary = Color(0xFF2563EB),
                    tertiary = Color(0xFFD97706),
                    background = Color(0xFFF8FAFC),
                    surface = Color.White,
                    onPrimary = Color.White,
                    onBackground = Color(0xFF0F172A),
                    onSurface = Color(0xFF0F172A)
                )
            },
            content = {
                val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
                val pendingRecoverySecret by subscriptionViewModel.pendingRecoverySecretDialog.collectAsStateWithLifecycle()
                val needsMigrationPrompt by subscriptionViewModel.needsAccountMigrationPrompt.collectAsStateWithLifecycle()
                val isSubmittingMigration by subscriptionViewModel.isSubmittingMigration.collectAsStateWithLifecycle()
                val migrationError by subscriptionViewModel.migrationError.collectAsStateWithLifecycle()
                val migrationConflictDetected by subscriptionViewModel.migrationConflictDetected.collectAsStateWithLifecycle()
                val shouldShowStartupAccountPrompt by subscriptionViewModel.shouldShowStartupAccountPrompt.collectAsStateWithLifecycle()
                val isSubmittingStartupAccount by subscriptionViewModel.isSubmittingStartupAccount.collectAsStateWithLifecycle()
                val startupAccountError by subscriptionViewModel.startupAccountError.collectAsStateWithLifecycle()
                val startupAccountConflictDetected by subscriptionViewModel.startupAccountConflictDetected.collectAsStateWithLifecycle()
                val pendingRecoveryPrefillPhone by subscriptionViewModel.pendingRecoveryPrefillPhone.collectAsStateWithLifecycle()
                val pendingRecoveryChallenge by subscriptionViewModel.pendingRecoveryChallenge.collectAsStateWithLifecycle()
                val showBulkImportDialog by viewModel.showBulkImportDialog.collectAsStateWithLifecycle()

                // Auto-lock immediately if 100 free contacts are reached or subscription expires/is revoked
                LaunchedEffect(hasAppAccess, currentScreen) {
                    if (currentScreen != Screen.SPLASH &&
                        currentScreen != Screen.SUBSCRIPTION_GATE &&
                        // currentScreen != Screen.ACCOUNT_RECOVERY &&
                        currentScreen != Screen.IDENTITY_RECOVERY &&
                        !hasAppAccess
                    ) {
                        viewModel.stopMonitoring()
                        viewModel.navigateTo(Screen.SUBSCRIPTION_GATE)
                    }
                }

                val context = LocalContext.current

                when (currentScreen) {
                    Screen.SPLASH -> {
                        SplashScreen(onFinished = {
                            subscriptionViewModel.verifySessionOnLaunch { isAllowed ->
                                if (isAllowed) {
                                    viewModel.navigateTo(Screen.DASHBOARD)
                                    viewModel.tryStartMonitoringAutomatically()
                                } else {
                                    viewModel.stopMonitoring()
                                    viewModel.navigateTo(Screen.SUBSCRIPTION_GATE)
                                }
                            }
                        })
                    }
                    Screen.SUBSCRIPTION_GATE -> {
                        SubscriptionGateScreen(
                            subscriptionViewModel = subscriptionViewModel,
                            canNavigateBack = hasAppAccess,
                            onNavigateBack = {
                                if (hasAppAccess) {
                                    viewModel.navigateTo(Screen.DASHBOARD)
                                }
                            },
                            // تم تعليق الشاشة المستقلة لكود الاستعادة فقط لصالح شاشة الاستعادة الموحدة (الإيميل/الجوال + كود الاستعادة)
                            onOpenRecovery = null,
                            onOpenIdentityRecovery = {
                                viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                            },
                            onUnlocked = {
                                viewModel.navigateTo(Screen.DASHBOARD)
                                viewModel.tryStartMonitoringAutomatically()
                            }
                        )
                    }
                    /*
                    Screen.ACCOUNT_RECOVERY if !hasAppAccess -> {
                        Scaffold(
                            topBar = {
                                CenterAlignedTopAppBar(
                                    title = {
                                        Text(
                                            text = tr("استعادة الحساب", "Recover Account"),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp
                                        )
                                    }
                                )
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                                    .background(MaterialTheme.colorScheme.background)
                            ) {
                                AccountRecoveryScreen(
                                    subscriptionViewModel = subscriptionViewModel,
                                    canNavigateBack = true,
                                    onBack = { viewModel.navigateTo(Screen.SUBSCRIPTION_GATE) },
                                    onReactivated = {
                                        viewModel.navigateTo(Screen.DASHBOARD)
                                        viewModel.tryStartMonitoringAutomatically()
                                    }
                                )
                            }
                        }
                    }
                    */
                    Screen.IDENTITY_RECOVERY if !hasAppAccess -> {
                        IdentityRecoveryScreen(
                            showTopBar = true,
                            prefillPhone = pendingRecoveryPrefillPhone,
                            initialChallenge = pendingRecoveryChallenge,
                            onInitialHandoffConsumed = { subscriptionViewModel.consumePendingRecoveryHandoff() },
                            onSuccess = { oldUserId ->
                                Toast.makeText(
                                    context,
                                    trText(appLanguage, "تم استعادة هويتك: $oldUserId", "Identity restored: $oldUserId"),
                                    Toast.LENGTH_LONG
                                ).show()
                                subscriptionViewModel.onIdentityRecovered(oldUserId) {
                                    if (subscriptionViewModel.hasAppAccess.value) {
                                        viewModel.navigateTo(Screen.DASHBOARD)
                                        viewModel.tryStartMonitoringAutomatically()
                                    } else {
                                        viewModel.navigateTo(Screen.SUBSCRIPTION_GATE)
                                    }
                                }
                            },
                            onSkip = {
                                viewModel.navigateTo(Screen.SUBSCRIPTION_GATE)
                            }
                        )
                    }
                    else -> {
                        AppNavigationDrawer(
                            viewModel = viewModel,
                            subscriptionViewModel = subscriptionViewModel,
                            currentScreen = currentScreen
                        )
                    }
                }

                if (pendingRecoverySecret != null) {
                    RecoverySecretOneTimeDialog(
                        secret = pendingRecoverySecret.orEmpty(),
                        onConfirmSaved = { subscriptionViewModel.confirmRecoverySecretSaved() }
                    )
                } else if (needsMigrationPrompt &&
                    currentScreen != Screen.SPLASH &&
                    // currentScreen != Screen.ACCOUNT_RECOVERY &&
                    currentScreen != Screen.IDENTITY_RECOVERY
                ) {
                    ExistingAccountMigrationDialog(
                        errorMessage = migrationError,
                        isSubmitting = isSubmittingMigration,
                        onInputChanged = { subscriptionViewModel.clearMigrationError() },
                        showRecoveryAction = migrationConflictDetected,
                        onNavigateToRecovery = {
                            subscriptionViewModel.prepareRecoveryHandoffFromConflict()
                            subscriptionViewModel.clearMigrationError()
                            viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                        },
                        onSubmit = { input ->
                            subscriptionViewModel.submitExistingUserMigration(
                                accountInput = input,
                                onAccountAlreadyExists = { reason, _ ->
                                    Toast.makeText(
                                        context,
                                        trText(appLanguage, reason, "Phone number already in use. Enter your secret recovery code."),
                                        Toast.LENGTH_LONG
                                    ).show()
                                    viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                                }
                            )
                        }
                    )
                } else if (shouldShowStartupAccountPrompt &&
                    currentScreen != Screen.SPLASH &&
                    currentScreen != Screen.SUBSCRIPTION_GATE &&
                    currentScreen != Screen.IDENTITY_RECOVERY
                ) {
                    StartupRecoveryAccountDialog(
                        errorMessage = startupAccountError,
                        isSubmitting = isSubmittingStartupAccount,
                        onInputChanged = { subscriptionViewModel.clearStartupAccountError() },
                        onSubmit = { isEmail, email, countryCode, phone ->
                            subscriptionViewModel.submitStartupRecoveryAccount(
                                isEmailMode = isEmail,
                                emailInput = email,
                                countryCodeInput = countryCode,
                                phoneInput = phone,
                                onDeferredOffline = { reason ->
                                    Toast.makeText(
                                        context,
                                        trText(
                                            appLanguage,
                                            reason,
                                            "No internet connection. App access is allowed, and your phone number will NOT be saved locally until verified online."
                                        ),
                                        Toast.LENGTH_LONG
                                    ).show()
                                },
                                onAccountAlreadyExists = { reason, _ ->
                                    Toast.makeText(
                                        context,
                                        trText(appLanguage, reason, "Phone number already in use. Enter your secret recovery code."),
                                        Toast.LENGTH_LONG
                                    ).show()
                                    viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                                }
                            ) { synced ->
                                Toast.makeText(
                                    context,
                                    trText(
                                        appLanguage,
                                        if (synced) "تم التحقق من الحساب وحفظه وتأمينه بنجاح."
                                        else "تم الحفظ.",
                                        if (synced) "Account recovery contact verified, saved & secured."
                                        else "Saved."
                                    ),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onDismissForever = { subscriptionViewModel.dismissStartupAccountPromptForever() },
                        showRecoveryAction = startupAccountConflictDetected,
                        onNavigateToRecovery = {
                            subscriptionViewModel.prepareRecoveryHandoffFromConflict()
                            subscriptionViewModel.clearStartupAccountError()
                            viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                        }
                    )
                }

                if (showBulkImportDialog &&
                    hasAppAccess &&
                    currentScreen != Screen.SPLASH &&
                    currentScreen != Screen.SUBSCRIPTION_GATE
                ) {
                    BulkCaptureDialog(
                        viewModel = viewModel,
                        onSaved = { saved, skipped ->
                            Toast.makeText(
                                context,
                                "تم حفظ $saved عميل جديد (وتخطي $skipped).",
                                Toast.LENGTH_LONG
                            ).show()
                        },
                        onDismiss = { viewModel.dismissBulkImportDialog() }
                    )
                }
            }
        )
    }
}

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    LaunchedEffect(key1 = true) {
        delay(2200)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(24.dp)
        ) {
            Surface(
                modifier = Modifier
                    .size(width = 208.dp, height = 174.dp)
                    .border(
                        width = 2.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFF0284C7), Color(0xFF06B6D4))
                        ),
                        shape = RoundedCornerShape(28.dp)
                    ),
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 10.dp
            ) {
                Image(
                    painter = painterResource(id = R.drawable.brand_logo),
                    contentDescription = tr("شعار التطبيق", "App Logo"),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = tr("حفظ جهات الاتصال| الأحمدي", "حفظ جهات الاتصال| الأحمدي"),
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = tr("حفظ الأرقام والعملاء تلقائياً • AutoSave CRM", "AutoSave Contacts CRM"),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = tr(
                    "نظام الـ CRM المتكامل والذكي لحفظ العملاء تلقائياً",
                    "Smart integrated CRM to auto-save contacts from every channel"
                ),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(48.dp))

            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.secondary,
                strokeWidth = 3.dp,
                modifier = Modifier.size(40.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = tr(
                    "جاري تهيئة التطبيق والتحقق من الاتصال...",
                    "Initializing app and verifying connection..."
                ),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        }
    }
}

@Composable
fun AppNavigationDrawer(
    viewModel: CrmViewModel,
    subscriptionViewModel: SubscriptionViewModel,
    currentScreen: Screen
) {
    BackHandler(enabled = currentScreen != Screen.DASHBOARD) {
        viewModel.navigateTo(Screen.DASHBOARD)
    }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Observe statistics, appearance, language & subscription state
    val totalContacts by viewModel.contactsCount.collectAsStateWithLifecycle()
    val darkTheme by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val activeSubscription by subscriptionViewModel.activeSubscription.collectAsStateWithLifecycle()
    val freeAccessState by subscriptionViewModel.freeAccessState.collectAsStateWithLifecycle()
    val nowMillis by subscriptionViewModel.nowMillis.collectAsStateWithLifecycle()
    val isCurrentlySubscribed = activeSubscription != null && !activeSubscription!!.isExpired(nowMillis)

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.background,
                modifier = Modifier.width(310.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .testTag("navigation_drawer_scroll_column")
                ) {
                // Drawer header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 32.dp)
                ) {
                    Column {
                        Surface(
                            modifier = Modifier
                                .size(width = 116.dp, height = 98.dp)
                                .border(1.5.dp, Color(0xFFE0F2FE), RoundedCornerShape(18.dp)),
                            shape = RoundedCornerShape(18.dp),
                            color = Color.White,
                            shadowElevation = 6.dp
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.brand_logo),
                                contentDescription = tr("شعار التطبيق", "App Logo"),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(4.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = tr("حفظ جهات الاتصال| الأحمدي", "حفظ جهات الاتصال| الأحمدي"),
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tr("AutoSave CRM • حفظ وإدارة العملاء تلقائياً", "AutoSave Contacts CRM • Smart Lead Management"),
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Menu items
                DrawerMenuItem(
                    label = tr("الرئيسية", "Home"),
                    testTag = "menu_item_home",
                    icon = Icons.Filled.Dashboard,
                    isSelected = currentScreen == Screen.DASHBOARD,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.DASHBOARD)
                    }
                )

                DrawerMenuItem(
                    label = tr("العملاء المحفوظون", "Saved Contacts"),
                    testTag = "menu_item_contacts",
                    icon = Icons.Filled.People,
                    isSelected = currentScreen == Screen.SAVED_CONTACTS,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.SAVED_CONTACTS)
                    }
                )

                DrawerMenuItem(
                    label = tr("السجل والتدقيق", "Audit Logs"),
                    testTag = "menu_item_logs",
                    icon = Icons.Filled.HistoryToggleOff,
                    isSelected = currentScreen == Screen.LOGS,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.LOGS)
                    }
                )

                DrawerMenuItem(
                    label = tr("التصدير والمشاركة", "Export & Share"),
                    testTag = "menu_item_export",
                    icon = Icons.Filled.Share,
                    isSelected = currentScreen == Screen.EXPORT,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.EXPORT)
                    }
                )

                DrawerMenuItem(
                    label = tr("إدارة الصلاحيات", "Permissions"),
                    testTag = "menu_item_permissions",
                    icon = Icons.Filled.AdminPanelSettings,
                    isSelected = currentScreen == Screen.PERMISSIONS,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.PERMISSIONS)
                    }
                )

                DrawerMenuItem(
                    label = tr("الإعدادات", "Settings"),
                    testTag = "menu_item_settings",
                    icon = Icons.Filled.Settings,
                    isSelected = currentScreen == Screen.SETTINGS,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.SETTINGS)
                    }
                )

                DrawerMenuItem(
                    label = tr("تفاصيل اشتراكي", "My Subscription Details"),
                    testTag = "menu_item_subscription_details",
                    icon = Icons.Filled.ReceiptLong,
                    isSelected = currentScreen == Screen.SUBSCRIPTION_DETAILS,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.SUBSCRIPTION_DETAILS)
                    }
                )

                /*
                 * تم تعليق خيار شاشة كود الاستعادة المستقلة لصالح شاشة الاستعادة عبر الإيميل أو الجوال + كود الاستعادة.
                DrawerMenuItem(
                    label = tr("استعادة الحساب", "Recover Account"),
                    testTag = "menu_item_account_recovery",
                    icon = Icons.Filled.Restore,
                    isSelected = currentScreen == Screen.ACCOUNT_RECOVERY,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.ACCOUNT_RECOVERY)
                    }
                )
                */

                DrawerMenuItem(
                    label = tr("استعادة الهوية بعد الفورمات", "Recover Identity"),
                    testTag = "menu_item_identity_recovery",
                    icon = Icons.Filled.ManageAccounts,
                    isSelected = currentScreen == Screen.IDENTITY_RECOVERY,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                    }
                )

                DrawerMenuItem(
                    label = if (isCurrentlySubscribed) {
                        tr("حالة الاشتراك (مشترك بالفعل)", "Subscription Status (Active)")
                    } else {
                        tr(
                            "تفعيل الاشتراك (${freeAccessState.remainingContacts} مجاني)",
                            "Activate Plan (${freeAccessState.remainingContacts} free left)"
                        )
                    },
                    testTag = "menu_item_subscription",
                    icon = if (isCurrentlySubscribed) Icons.Filled.Verified else Icons.Filled.VerifiedUser,
                    isSelected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.navigateTo(Screen.SUBSCRIPTION_GATE)
                    }
                )

                DrawerMenuItem(
                    label = tr("قناة تحديثات التطبيق", "App Updates Channel"),
                    testTag = "menu_item_updates_channel",
                    icon = Icons.Filled.Campaign,
                    isSelected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        val opened = SubscriptionConstants.openUpdatesChannel(context)
                        if (!opened) {
                            Toast.makeText(
                                context,
                                "تم نسخ رابط قناة ${SubscriptionConstants.UPDATES_WHATSAPP_CHANNEL_NAME}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Footer section
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                val effectiveUsedCount = if (isCurrentlySubscribed) {
                    activeSubscription?.usedContacts ?: totalContacts
                } else {
                    freeAccessState.usedContacts
                }
                val deletedCount = if (isCurrentlySubscribed) {
                    activeSubscription?.deletedContacts ?: 0
                } else {
                    freeAccessState.deletedContacts
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (deletedCount > 0) {
                        Text(
                            text = tr("المحفوظ حالياً: $totalContacts", "Currently Saved: $totalContacts"),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tr(
                                "المحسوب فعلياً: $effectiveUsedCount (محذوف: $deletedCount)",
                                "Effective Usage: $effectiveUsedCount (Deleted: $deletedCount)"
                            ),
                            fontSize = 11.sp,
                            color = Color(0xFFF59E0B)
                        )
                    } else {
                        Text(
                            text = tr("إجمالي العملاء: $totalContacts", "Total Contacts: $totalContacts"),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = tr("الإصدار v${BuildConfig.VERSION_NAME}", "Version v${BuildConfig.VERSION_NAME}"),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = when (currentScreen) {
                                Screen.DASHBOARD -> tr("لوحة التحكم", "Dashboard")
                                Screen.SAVED_CONTACTS -> tr("العملاء المحفوظون", "Saved Contacts")
                                Screen.LOGS -> tr("سجلات النظام", "System Logs")
                                Screen.EXPORT -> tr("تصدير ومشاركة الجهات", "Export & Share")
                                Screen.PERMISSIONS -> tr("إدارة الصلاحيات", "Permissions")
                                Screen.SETTINGS -> tr("الإعدادات", "Settings")
                                Screen.SUBSCRIPTION_DETAILS -> tr("تفاصيل اشتراكي", "Subscription Details")
                                // Screen.ACCOUNT_RECOVERY -> tr("استعادة الحساب", "Account Recovery")
                                Screen.IDENTITY_RECOVERY -> tr("استعادة الحساب بعد الفورمات", "Identity Recovery")
                                else -> ""
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("drawer_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = tr("فتح القائمة الجانبية", "Open navigation menu")
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.navigateTo(Screen.SUBSCRIPTION_GATE) },
                            modifier = Modifier.testTag("topbar_activate_subscription_button")
                        ) {
                            Icon(
                                imageVector = if (isCurrentlySubscribed) Icons.Filled.Verified else Icons.Filled.VpnKey,
                                contentDescription = if (isCurrentlySubscribed) {
                                    tr("أنت بالفعل مشترك", "Already subscribed")
                                } else {
                                    tr("مباشرة التفعيل والاشتراك", "Activate subscription")
                                },
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleTheme() },
                            modifier = Modifier.testTag("topbar_theme_button")
                        ) {
                            Icon(
                                imageVector = if (darkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = tr("تبديل المظهر", "Toggle Dark/Light Mode")
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                when (currentScreen) {
                    Screen.DASHBOARD -> DashboardScreen(viewModel, subscriptionViewModel)
                    Screen.SAVED_CONTACTS -> SavedContactsScreen(viewModel)
                    Screen.LOGS -> LogsScreen(viewModel)
                    Screen.EXPORT -> ExportScreen(viewModel)
                    Screen.PERMISSIONS -> PermissionsScreen(viewModel)
                    Screen.SETTINGS -> SettingsScreen(viewModel, subscriptionViewModel)
                    Screen.SUBSCRIPTION_DETAILS -> SubscriptionDetailsScreen(
                        subscriptionViewModel = subscriptionViewModel,
                        onOpenRecovery = null,
                        onOpenIdentityRecovery = { viewModel.navigateTo(Screen.IDENTITY_RECOVERY) },
                        onNavigateBack = { viewModel.navigateTo(Screen.DASHBOARD) }
                    )
                    /*
                    Screen.ACCOUNT_RECOVERY -> AccountRecoveryScreen(
                        subscriptionViewModel = subscriptionViewModel,
                        canNavigateBack = true,
                        onBack = { viewModel.navigateTo(Screen.SETTINGS) },
                        onReactivated = { viewModel.navigateTo(Screen.DASHBOARD) }
                    )
                    */
                    Screen.IDENTITY_RECOVERY -> {
                        val pendingRecoveryPrefillPhone by subscriptionViewModel.pendingRecoveryPrefillPhone.collectAsStateWithLifecycle()
                        val pendingRecoveryChallenge by subscriptionViewModel.pendingRecoveryChallenge.collectAsStateWithLifecycle()
                        IdentityRecoveryScreen(
                            showTopBar = false,
                            prefillPhone = pendingRecoveryPrefillPhone,
                            initialChallenge = pendingRecoveryChallenge,
                            onInitialHandoffConsumed = { subscriptionViewModel.consumePendingRecoveryHandoff() },
                            onSuccess = { oldUserId ->
                            Toast.makeText(
                                context,
                                trText(appLanguage, "تم استعادة هويتك: $oldUserId", "Identity restored: $oldUserId"),
                                Toast.LENGTH_LONG
                            ).show()
                            subscriptionViewModel.onIdentityRecovered(oldUserId) {
                                viewModel.navigateTo(Screen.SETTINGS)
                            }
                        },
                        onSkip = {
                            viewModel.navigateTo(Screen.SETTINGS)
                        }
                    )
                    }
                    else -> {}
                }
            }
        }
    }
}

@Composable
fun DrawerMenuItem(
    label: String,
    testTag: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        label = { Text(text = label, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
        selected = isSelected,
        icon = { Icon(imageVector = icon, contentDescription = null) },
        onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedContainerColor = Color.Transparent,
            unselectedIconColor = Color.Gray,
            unselectedTextColor = MaterialTheme.colorScheme.onBackground
        ),
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .height(52.dp)
            .testTag(testTag)
    )
}

@Composable
fun DashboardScreen(
    viewModel: CrmViewModel,
    subscriptionViewModel: SubscriptionViewModel
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val totalContacts by viewModel.contactsCount.collectAsStateWithLifecycle()
    val latestContact by viewModel.latestContact.collectAsStateWithLifecycle()
    val isRunning by viewModel.isServiceRunning.collectAsStateWithLifecycle()
    val contactPrefix by viewModel.contactNamePrefix.collectAsStateWithLifecycle()
    val activeSubscription by subscriptionViewModel.activeSubscription.collectAsStateWithLifecycle()
    val freeAccessState by subscriptionViewModel.freeAccessState.collectAsStateWithLifecycle()
    val dbStatus by subscriptionViewModel.dbConnectionStatus.collectAsStateWithLifecycle()
    val isRefreshingDb by subscriptionViewModel.isRefreshingIdentity.collectAsStateWithLifecycle()
    val nowMillis by subscriptionViewModel.nowMillis.collectAsStateWithLifecycle()

    val permGranted by viewModel.permissionsGranted.collectAsStateWithLifecycle()
    val notifGranted by viewModel.notificationAccessGranted.collectAsStateWithLifecycle()
    val callScreeningGranted by viewModel.callScreeningGranted.collectAsStateWithLifecycle()
    val waNotifEnabled by viewModel.whatsAppNotifEnabled.collectAsStateWithLifecycle()
    val w4bNotifEnabled by viewModel.whatsAppBusinessNotifEnabled.collectAsStateWithLifecycle()
    val callNotifEnabled by viewModel.callNotifEnabled.collectAsStateWithLifecycle()
    val smsNotifEnabled by viewModel.smsNotifEnabled.collectAsStateWithLifecycle()
    val accessibilityGranted by viewModel.accessibilityGranted.collectAsStateWithLifecycle()
    val scrollCaptureEnabled by viewModel.scrollCaptureEnabled.collectAsStateWithLifecycle()

    LaunchedEffect(key1 = true) {
        viewModel.checkAllPermissionStates()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            if (activeSubscription != null && !activeSubscription!!.isExpired(nowMillis)) {
                SubscriptionStatusCard(
                    info = activeSubscription,
                    nowMillis = nowMillis
                )
            } else {
                val dashboardIdentity by subscriptionViewModel.identitySnapshot.collectAsStateWithLifecycle()
                FreeUsageStatusCard(
                    freeState = freeAccessState,
                    userId = dashboardIdentity.userId,
                    onActivateCodeClick = {
                        viewModel.navigateTo(Screen.SUBSCRIPTION_GATE)
                    }
                )
            }
        }
        if (dbStatus !is gamalprojects.autosavecontactscrm.akramalahmadi.repositories.DbConnectionStatus.Checking) {
            item {
                ServerConnectionBadgeCard(
                    dbStatus = dbStatus,
                    isBusy = isRefreshingDb,
                    onRetrySync = {
                        subscriptionViewModel.syncConnectionAndUserData(onAutoUnlocked = {
                            Toast.makeText(
                                context,
                                trText(appLanguage, "تم تفعيل اشتراكك بنجاح!", "Subscription activated successfully!"),
                                Toast.LENGTH_SHORT
                            ).show()
                        })
                    }
                )
            }
        }
        // Monitoring status card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = tr("حالة الخدمة", "Service Status"),
                                fontSize = 14.sp,
                                color = Color.Gray
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (isRunning) Color(0xFF10B981) else Color.Red)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (isRunning) {
                                        tr("رصد نشط بالخلفية", "Active in Background")
                                    } else {
                                        tr("متوقفة", "Stopped")
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = if (isRunning) Color(0xFF10B981) else Color.Red
                                )
                            }
                        }
                        Switch(
                            checked = isRunning,
                            onCheckedChange = { viewModel.toggleService() },
                            modifier = Modifier.testTag("switch_service_activation")
                        )
                    }
                    if (!permGranted) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Red.copy(alpha = 0.08f))
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(imageVector = Icons.Filled.Warning, contentDescription = null, tint = Color.Red)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr(
                                    "يرجى منح صلاحيات التشغيل لتفعيل التتبع المتكامل.",
                                    "Please grant runtime permissions to enable full monitoring."
                                ),
                                color = Color.Red,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Stats summary Grid
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // Total contacts card
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    val dashSubscribed = activeSubscription != null && !activeSubscription!!.isExpired(nowMillis)
                    val dashEffective = if (dashSubscribed) {
                        activeSubscription?.usedContacts ?: totalContacts
                    } else {
                        freeAccessState.usedContacts
                    }
                    val dashDeleted = if (dashSubscribed) {
                        activeSubscription?.deletedContacts ?: 0
                    } else {
                        freeAccessState.deletedContacts
                    }
                    Column(
                        modifier = Modifier
                            .padding(16.dp)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(imageVector = Icons.Filled.People, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(text = tr("إجمالي العملاء", "Total Contacts"), fontSize = 12.sp, color = Color.Gray)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(text = "$totalContacts", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        if (dashDeleted > 0) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tr(
                                    "محسوب فعلياً: $dashEffective • محذوف: $dashDeleted",
                                    "Counted: $dashEffective • Deleted: $dashDeleted"
                                ),
                                fontSize = 10.sp,
                                color = Color(0xFFF59E0B),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Last added contact
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .padding(16.dp)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.1f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(imageVector = Icons.Filled.PersonAdd, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(text = tr("آخر عميل مضاف", "Latest Contact"), fontSize = 12.sp, color = Color.Gray)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = latestContact?.name ?: "—",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Integrations Status Checklist
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = tr("جاهزية الأنظمة المدمجة", "Integrated Channels Readiness"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    val waActive = notifGranted && waNotifEnabled
                    val w4bActive = notifGranted && w4bNotifEnabled
                    val callNotifActive = notifGranted && callNotifEnabled
                    val smsNotifActive = notifGranted && smsNotifEnabled
                    val goToPermissions = { viewModel.navigateTo(Screen.PERMISSIONS) }

                    IntegrationItemRow(
                        tr("صلاحيات جهات الاتصال والإشعارات", "Contacts & Notifications Permissions"),
                        permGranted,
                        onClick = goToPermissions
                    )
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    IntegrationItemRow(
                        tr("فرز المكالمات الواردة والصادرة", "Call Screening (Incoming & Outgoing)"),
                        callScreeningGranted,
                        onClick = goToPermissions
                    )
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    IntegrationStatusItemRow(
                        title = tr("واتساب (رصد الإشعارات)", "WhatsApp (Notifications)"),
                        statusText = when {
                            waActive -> tr("مفعل ومستقر", "Active & Ready")
                            !waNotifEnabled -> tr("متوقف يدوياً", "Paused Manually")
                            else -> tr("يحتاج تنشيط", "Needs Activation")
                        },
                        isActive = waActive,
                        isManuallyPaused = !waNotifEnabled && notifGranted,
                        onClick = goToPermissions
                    )
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    IntegrationStatusItemRow(
                        title = tr("واتساب الأعمال (رصد الإشعارات)", "WhatsApp Business (Notifications)"),
                        statusText = when {
                            w4bActive -> tr("مفعل ومستقر", "Active & Ready")
                            !w4bNotifEnabled -> tr("متوقف يدوياً", "Paused Manually")
                            else -> tr("يحتاج تنشيط", "Needs Activation")
                        },
                        isActive = w4bActive,
                        isManuallyPaused = !w4bNotifEnabled && notifGranted,
                        onClick = goToPermissions
                    )
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    IntegrationStatusItemRow(
                        title = tr("إشعارات المكالمات والفائتة", "Call & Missed Call Notifications"),
                        statusText = when {
                            callNotifActive -> tr("مفعل ومستقر", "Active & Ready")
                            !callNotifEnabled -> tr("متوقف يدوياً", "Paused Manually")
                            else -> tr("يحتاج تنشيط", "Needs Activation")
                        },
                        isActive = callNotifActive,
                        isManuallyPaused = !callNotifEnabled && notifGranted,
                        onClick = goToPermissions
                    )
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    IntegrationStatusItemRow(
                        title = tr("إشعارات الرسائل النصية (SMS)", "SMS Notifications"),
                        statusText = when {
                            smsNotifActive -> tr("مفعل ومستقر", "Active & Ready")
                            !smsNotifEnabled -> tr("متوقف يدوياً", "Paused Manually")
                            else -> tr("يحتاج تنشيط", "Needs Activation")
                        },
                        isActive = smsNotifActive,
                        isManuallyPaused = !smsNotifEnabled && notifGranted,
                        onClick = goToPermissions
                    )
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    val scrollCaptureActive = accessibilityGranted && scrollCaptureEnabled
                    IntegrationStatusItemRow(
                        title = tr("الحفظ أثناء التمرير (واتساب والأعمال)", "Scroll Capture (WhatsApp)"),
                        statusText = when {
                            scrollCaptureActive -> tr("مفعل ومستقر", "Active & Ready")
                            accessibilityGranted && !scrollCaptureEnabled -> tr("متوقف يدوياً", "Paused Manually")
                            else -> tr("اختياري — يحتاج تفعيل", "Optional — Needs Activation")
                        },
                        isActive = scrollCaptureActive,
                        isManuallyPaused = accessibilityGranted && !scrollCaptureEnabled,
                        onClick = goToPermissions
                    )
                    Divider(modifier = Modifier.padding(vertical = 8.dp))
                    IntegrationStatusItemRow(
                        title = tr("الالتقاط السريع (لصق / مشاركة / ملف واتساب)", "Quick Bulk Capture (Paste / Share / File)"),
                        statusText = tr("متاح وآمن", "Ready & Safe"),
                        isActive = true,
                        isManuallyPaused = false,
                        onClick = { viewModel.openBulkImportDialog() }
                    )
                }
            }
        }

        // Quick tip info card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                    Icon(imageVector = Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = tr("فكرة الحفظ الذكي المدمجة", "Smart Auto-Save Workflow"),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tr(
                                "بمجرد وصول أي اتصال أو رسالة SMS أو إشعار واتساب أو واتساب الأعمال لرقم مجهول غير محفوظ على الهاتف، يتم تلقائيًا حفظ الرقم برمز مسلسل ($contactPrefix 1، $contactPrefix 2...) ويمكنك تعديل الاسم الثابت من الإعدادات.",
                                "Whenever an unknown number arrives via Call, SMS, WhatsApp, or WhatsApp Business, it is automatically saved sequentially ($contactPrefix 1, $contactPrefix 2...). You can customize the naming prefix anytime in Settings."
                            ),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun IntegrationItemRow(
    title: String,
    isWorking: Boolean,
    onClick: (() -> Unit)? = null
) {
    IntegrationStatusItemRow(
        title = title,
        statusText = if (isWorking) tr("مفعل ومستقر", "Active & Ready") else tr("يحتاج تنشيط", "Needs Activation"),
        isActive = isWorking,
        isManuallyPaused = false,
        onClick = onClick
    )
}

@Composable
fun IntegrationStatusItemRow(
    title: String,
    statusText: String,
    isActive: Boolean,
    isManuallyPaused: Boolean,
    onClick: (() -> Unit)? = null
) {
    val accentColor = when {
        isActive -> Color(0xFF10B981)
        isManuallyPaused -> Color(0xFF64748B)
        else -> Color(0xFFF59E0B)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onClick() }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                } else {
                    Modifier
                }
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = statusText,
                color = accentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = when {
                    isActive -> Icons.Filled.CheckCircle
                    isManuallyPaused -> Icons.Filled.PauseCircle
                    else -> Icons.Filled.Cancel
                },
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun SavedContactsScreen(viewModel: CrmViewModel) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val list by viewModel.contacts.collectAsStateWithLifecycle()
    val allContacts by viewModel.allContacts.collectAsStateWithLifecycle()
    val searchStr by viewModel.searchQuery.collectAsStateWithLifecycle()
    val activeSourceFilter by viewModel.contactFilterSource.collectAsStateWithLifecycle()
    val activeDateFilter by viewModel.contactDateFilter.collectAsStateWithLifecycle()
    val isSelectionMode by viewModel.isSelectionMode.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedContactIds.collectAsStateWithLifecycle()

    val selectedContacts = remember(list, allContacts, selectedIds) {
        allContacts.filter { it.id in selectedIds }
    }
    val allVisibleSelected = remember(list, selectedIds) {
        list.isNotEmpty() && list.all { it.id in selectedIds }
    }

    var showEditDialog by remember { mutableStateOf<Contact?>(null) }
    var showDeleteDialog by remember { mutableStateOf<Contact?>(null) }
    var showPurgeAllDialog by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var exportSelectedOnly by remember { mutableStateOf(false) }
    var shareTargetContact by remember { mutableStateOf<Contact?>(null) }

    BackHandler(enabled = isSelectionMode) {
        viewModel.exitSelectionMode()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search bar filled style
        OutlinedTextField(
            value = searchStr,
            onValueChange = { viewModel.setSearchQuery(it) },
            placeholder = { Text(text = tr("بحث عن عميل...", "Search contacts...")) },
            leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (searchStr.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setSearchQuery("") }) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = tr("مسح البحث", "Clear search")
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)
                .testTag("search_contacts_input"),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface
            )
        )

        // Source filter chips + quick export/share action
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val contactSources = listOf("الكل", "واتساب", "واتساب الأعمال", "مكالمة", "رسالة SMS")
                contactSources.forEach { src ->
                    val selected = src == activeSourceFilter
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setContactFilterSource(src) },
                        label = {
                            Text(
                                text = displaySourceLabel(src, appLanguage),
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        modifier = Modifier.testTag("contacts_filter_$src")
                    )
                }
            }

            FilledTonalButton(
                onClick = { viewModel.openBulkImportDialog() },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("contacts_quick_import_button")
            ) {
                Icon(
                    imageVector = Icons.Default.FileUpload,
                    contentDescription = tr("استيراد جهات اتصال", "Import Contacts"),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = tr("استيراد", "Import"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            FilledTonalButton(
                onClick = {
                    if (list.isEmpty()) {
                        Toast.makeText(
                            context,
                            trText(appLanguage, "لا توجد جهات اتصال لتصديرها.", "No contacts available to export."),
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        exportSelectedOnly = false
                        showExportSheet = true
                    }
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("contacts_quick_export_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = tr("تصدير ومشاركة", "Export & Share"),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = tr("تصدير (${list.size})", "Export (${list.size})"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Interaction date filter chips + Select mode / One-Tap Purge actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ContactDateFilter.entries.forEach { dateFilter ->
                    val selected = dateFilter == activeDateFilter
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setContactDateFilter(dateFilter) },
                        label = {
                            Text(
                                text = tr(dateFilter.labelAr, dateFilter.labelEn),
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("contacts_date_filter_${dateFilter.key}")
                    )
                }
            }

            if (list.isNotEmpty() && !isSelectionMode) {
                FilledTonalButton(
                    onClick = { viewModel.enterSelectionMode() },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("contacts_enter_select_mode_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Checklist,
                        contentDescription = tr("تحديد", "Select"),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = tr("تحديد", "Select"),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedButton(
                onClick = { showPurgeAllDialog = true },
                enabled = allContacts.isNotEmpty(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = BorderStroke(
                    1.dp,
                    if (allContacts.isNotEmpty()) MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                    else Color.Gray.copy(alpha = 0.25f)
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("contacts_purge_all_button")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteSweep,
                    contentDescription = tr("تفريغ الكل", "Clear All"),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = tr("تفريغ الكل", "Clear All"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Active multi-selection header bar
        AnimatedVisibility(visible = isSelectionMode) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("selection_mode_top_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { viewModel.exitSelectionMode() },
                            modifier = Modifier.testTag("selection_exit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = tr("إلغاء التحديد", "Exit selection")
                            )
                        }
                        Text(
                            text = tr(
                                "محدد: ${selectedContacts.size} من ${list.size}",
                                "Selected: ${selectedContacts.size} of ${list.size}"
                            ),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    TextButton(
                        onClick = {
                            if (allVisibleSelected) {
                                viewModel.clearContactSelection()
                            } else {
                                viewModel.selectAllVisibleContacts(list)
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("selection_toggle_all_button")
                    ) {
                        Text(
                            text = if (allVisibleSelected) {
                                tr("إلغاء الكل", "Clear All")
                            } else {
                                tr("تحديد الكل", "Select All")
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (list.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Filled.PeopleOutline,
                        contentDescription = null,
                        tint = Color.Gray,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = tr(
                            "لا يوجد عملاء محفوظون حتى الآن. سيتم إضافة العملاء تلقائياً عند تلقي مكالمات، رسائل أو إشعارات واتساب جديدة.",
                            "No saved contacts yet. Contacts will appear here automatically after calls, SMS, or WhatsApp messages."
                        ),
                        color = Color.Gray,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(list, key = { it.id }) { contact ->
                    ContactItemCard(
                        contact = contact,
                        isSelectionMode = isSelectionMode,
                        isSelected = contact.id in selectedIds,
                        onToggleSelect = { viewModel.toggleContactSelection(contact.id) },
                        onLongPress = { viewModel.enterSelectionMode(contact.id) },
                        onShare = { shareTargetContact = contact },
                        onEdit = { showEditDialog = contact },
                        onDelete = { showDeleteDialog = contact }
                    )
                }
                item { Spacer(modifier = Modifier.height(if (isSelectionMode && selectedContacts.isNotEmpty()) 12.dp else 20.dp)) }
            }
        }

        // Sticky bottom action bar when one or more contacts are selected
        AnimatedVisibility(visible = isSelectionMode && selectedContacts.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("selection_bottom_action_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            exportSelectedOnly = true
                            showExportSheet = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("selection_export_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("تصدير المحدد (${selectedContacts.size})", "Export (${selectedContacts.size})"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = { showDeleteSelectedDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("selection_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("حذف المحدد (${selectedContacts.size})", "Delete (${selectedContacts.size})"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        val exportSubset = if (exportSelectedOnly && selectedContacts.isNotEmpty()) selectedContacts else list
        val exportLabel = if (exportSelectedOnly && selectedContacts.isNotEmpty()) "المحدد" else activeSourceFilter
        ExportContactsModalSheet(
            contactsSubset = exportSubset,
            activeFilterLabel = exportLabel,
            viewModel = viewModel,
            onDismiss = {
                showExportSheet = false
                exportSelectedOnly = false
            }
        )
    }

    if (shareTargetContact != null) {
        SingleContactShareModalSheet(
            contact = shareTargetContact!!,
            viewModel = viewModel,
            onDismiss = { shareTargetContact = null }
        )
    }

    // Modal Edit Name Dialog
    if (showEditDialog != null) {
        var tempName by remember { mutableStateOf(showEditDialog!!.name) }
        AlertDialog(
            onDismissRequest = { showEditDialog = null },
            title = { Text(text = tr("تعديل اسم العميل", "Edit Contact Name")) },
            text = {
                Column {
                    Text(text = tr("اسم العميل الجديد:", "New contact name:"), fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tempName,
                        onValueChange = { tempName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (tempName.isNotBlank()) {
                        viewModel.updateContactName(showEditDialog!!, tempName.trim())
                        showEditDialog = null
                    }
                }) {
                    Text(text = tr("حفظ", "Save"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = null }) {
                    Text(text = tr("إلغاء", "Cancel"))
                }
            }
        )
    }

    // Modal Confirm Delete Dialog (with optional Phonebook removal & Blocklist addition)
    if (showDeleteDialog != null) {
        val target = showDeleteDialog!!
        var alsoDeleteFromPhone by remember(target.id) { mutableStateOf(false) }
        var alsoBlock by remember(target.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text(text = tr("حذف عميل", "Delete Contact")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = tr(
                            "هل أنت متأكد من رغبتك في حذف ${target.name}؟ تنبيه: يبقى الرقم محسوباً ضمن عدد الاستخدام الفعلي لباقتك حتى بعد حذفه.",
                            "Are you sure you want to delete ${target.name}? Note: This number still counts toward your plan usage."
                        ),
                        fontSize = 13.sp
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = alsoDeleteFromPhone,
                            onCheckedChange = { alsoDeleteFromPhone = it }
                        )
                        Text(
                            text = tr("حذف من دليل الهاتف أيضاً", "Also remove from phonebook"),
                            fontSize = 12.sp
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = alsoBlock,
                            onCheckedChange = { alsoBlock = it }
                        )
                        Text(
                            text = tr("إضافة الرقم لقائمة الحظر لمنع حفظه مجدداً", "Add to blocklist to prevent future auto-save"),
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteContact(
                            contact = target,
                            deleteFromPhonebook = alsoDeleteFromPhone,
                            alsoBlockNumber = alsoBlock
                        )
                        showDeleteDialog = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Red),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = tr("حذف", "Delete"), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(text = tr("إلغاء", "Cancel"))
                }
            }
        )
    }

    if (showPurgeAllDialog) {
        PurgeSavedContactsDialog(
            savedCount = allContacts.size,
            viewModel = viewModel,
            onDismiss = { showPurgeAllDialog = false }
        )
    }

    if (showDeleteSelectedDialog && selectedContacts.isNotEmpty()) {
        DeleteSelectedContactsDialog(
            selectedContacts = selectedContacts,
            viewModel = viewModel,
            onDismiss = { showDeleteSelectedDialog = false }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactItemCard(
    contact: Contact,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val appLanguage = LocalAppLanguage.current
    val sDateFormater = SimpleDateFormat(
        "yyyy/MM/dd HH:mm",
        if (appLanguage == AppLanguage.ARABIC) Locale("ar") else Locale.ENGLISH
    )
    val captureString = sDateFormater.format(Date(contact.timestamp))
    val avatarBadge = contact.name.filter { it.isDigit() }.ifEmpty {
        contact.name.trim().take(2).ifEmpty { "#" }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = if (isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    if (isSelectionMode) onToggleSelect()
                },
                onLongClick = { onLongPress() }
            )
            .testTag("contact_card_${contact.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSelectionMode) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onToggleSelect() },
                            modifier = Modifier.testTag("contact_checkbox_${contact.id}")
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = avatarBadge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = if (avatarBadge.length <= 2) 15.sp else 13.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(text = contact.name, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = contact.originalPhone,
                            fontSize = 12.sp,
                            color = Color.Gray,
                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                        )
                    }
                }

                // Share / Edit / Delete action row (hidden during multi-select so cards stay focused)
                if (!isSelectionMode) {
                    Row {
                        IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = tr("مشاركة", "Share"),
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                        IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = tr("تعديل", "Edit"),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(2.dp))
                        IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = tr("حذف", "Delete"),
                                tint = Color.Red,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Divider()
            Spacer(modifier = Modifier.height(10.dp))

            // Badges row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Connection badge source (independently styled for WhatsApp vs WhatsApp Business)
                val isBusinessWa = contact.source == WhatsAppMonitoringConfig.SOURCE_WHATSAPP_BUSINESS
                val isRegularWa = contact.source == WhatsAppMonitoringConfig.SOURCE_WHATSAPP
                val badgeColor = when {
                    isBusinessWa -> Color(0xFF0284C7)
                    isRegularWa -> Color(0xFF10B981)
                    else -> MaterialTheme.colorScheme.secondary
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeColor.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val icon = when {
                            isBusinessWa -> Icons.Default.Storefront
                            isRegularWa -> Icons.Default.ChatBubble
                            contact.source.contains("مكالمة") -> Icons.Default.Phone
                            contact.source == "رسالة SMS" -> Icons.Default.Sms
                            else -> Icons.Default.SettingsAccessibility
                        }
                        Icon(imageVector = icon, contentDescription = null, tint = badgeColor, modifier = Modifier.size(12.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = displaySourceLabel(contact.source, appLanguage),
                            color = badgeColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Interactions / sync details
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Loop, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = tr("تفاعل: ${contact.interactionCount}", "Events: ${contact.interactionCount}"),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )

                    Spacer(modifier = Modifier.width(10.dp))
                    val isSynced = contact.isSyncedToPhone
                    Icon(
                        imageVector = if (isSynced) Icons.Default.Check else Icons.Default.SyncProblem,
                        contentDescription = null,
                        tint = if (isSynced) Color(0xFF10B981) else Color(0xFFF59E0B),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isSynced) tr("مزامنة الهاتف", "Phone Synced") else tr("مكتنز محلياً", "Saved Locally"),
                        fontSize = 11.sp,
                        color = if (isSynced) Color(0xFF10B981) else Color(0xFFF59E0B)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = tr("رُصد: $captureString", "Captured: $captureString"),
                fontSize = 10.sp,
                color = Color.Gray
            )
        }
    }
}

@Composable
fun LogsScreen(viewModel: CrmViewModel) {
    val appLanguage = LocalAppLanguage.current
    val auditLogs by viewModel.logs.collectAsStateWithLifecycle()
    val activeFilter by viewModel.logFilterSource.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxSize()) {
        // Source Filter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val sources = listOf("الكل", "واتساب", "واتساب الأعمال", "مكالمة واردة", "رسالة SMS", "تعديل يدوي")
            sources.forEach { src ->
                val selected = src == activeFilter
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                        .clickable { viewModel.setLogFilterSource(src) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .border(1.dp, if (selected) Color.Transparent else Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                        .testTag("logs_filter_$src")
                ) {
                    Text(
                        text = displaySourceLabel(src, appLanguage),
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onBackground,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }

        Divider()

        // Clear button
        if (auditLogs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { viewModel.clearAllLogs() }) {
                    Icon(imageVector = Icons.Default.DeleteSweep, contentDescription = null, tint = Color.Red)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = tr("مسح سجلات عمليات التدقيق", "Clear Audit Logs"), color = Color.Red, fontSize = 13.sp)
                }
            }
        }

        // Logs display list
        if (auditLogs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(imageVector = Icons.Default.HistoryToggleOff, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(64.dp))
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = tr("سجل المعالجة فارغ حالياً.", "Audit log is currently empty."),
                        color = Color.Gray,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(auditLogs) { log ->
                    val sDateFormater = SimpleDateFormat(
                        "yyyy/MM/dd HH:mm:ss",
                        if (appLanguage == AppLanguage.ARABIC) Locale("ar") else Locale.ENGLISH
                    )
                    val logDate = sDateFormater.format(Date(log.timestamp))

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val statusColor = when (log.status) {
                                        "تم الحفظ تلقائياً" -> Color(0xFF10B981)
                                        "حذف العميل" -> Color.Red
                                        "تعديل الاسم" -> MaterialTheme.colorScheme.secondary
                                        else -> MaterialTheme.colorScheme.tertiary
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(statusColor)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = log.status, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Text(text = logDate, fontSize = 9.sp, color = Color.Gray)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = log.details, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f))
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = tr(
                                    "الهاتف: ${log.phone} | المصدر: ${log.source}",
                                    "Phone: ${log.phone} | Source: ${displaySourceLabel(log.source, appLanguage)}"
                                ),
                                fontSize = 10.sp,
                                color = Color.Gray,
                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                            )
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
fun PermissionsScreen(viewModel: CrmViewModel) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current

    val permGranted by viewModel.permissionsGranted.collectAsStateWithLifecycle()
    val notifGranted by viewModel.notificationAccessGranted.collectAsStateWithLifecycle()
    val callScreeningGranted by viewModel.callScreeningGranted.collectAsStateWithLifecycle()

    val waInstalled by viewModel.whatsAppInstalled.collectAsStateWithLifecycle()
    val w4bInstalled by viewModel.whatsAppBusinessInstalled.collectAsStateWithLifecycle()
    val waNotifEnabled by viewModel.whatsAppNotifEnabled.collectAsStateWithLifecycle()
    val w4bNotifEnabled by viewModel.whatsAppBusinessNotifEnabled.collectAsStateWithLifecycle()
    val callNotifEnabled by viewModel.callNotifEnabled.collectAsStateWithLifecycle()
    val smsNotifEnabled by viewModel.smsNotifEnabled.collectAsStateWithLifecycle()
    val accessibilityGranted by viewModel.accessibilityGranted.collectAsStateWithLifecycle()
    val scrollCaptureEnabled by viewModel.scrollCaptureEnabled.collectAsStateWithLifecycle()
    val waAccessEnabled by viewModel.whatsAppAccessEnabled.collectAsStateWithLifecycle()
    val w4bAccessEnabled by viewModel.whatsAppBusinessAccessEnabled.collectAsStateWithLifecycle()
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    // Setup permission launcher
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        viewModel.checkAllPermissionStates()
    }

    // Safe Call Screening role launcher (Android 10+)
    val callScreeningLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        viewModel.checkAllPermissionStates()
    }

    LaunchedEffect(key1 = true) {
        viewModel.checkAllPermissionStates()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Explanatory card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = tr("صلاحيات الوصول والتشغيل المتكاملة", "Integrated Access & Permissions"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = tr(
                            "تحكم في صلاحيات النظام الآمنة وخصص رصد الإشعارات لكل من واتساب وواتساب الأعمال بشكل مستقل تماماً.",
                            "Manage safe Android permissions and customize notification monitoring independently for WhatsApp and WhatsApp Business."
                        ),
                        fontSize = 11.sp,
                        color = Color.Gray,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // 1. Safe Android runtime permissions (Contacts + Notifications)
        item {
            PermissionControlCard(
                title = tr("صلاحيات جهات الاتصال والإشعارات", "Contacts & Notifications Permissions"),
                description = tr(
                    "يتطلب قراءة وكتابة جهات الاتصال للتحقق وحفظ الأرقام الجديدة، وإظهار إشعار الخدمة المستمرة.",
                    "Required to verify existing contacts, save unknown numbers, and display the foreground service notification."
                ),
                isGranted = permGranted,
                onClick = {
                    launcher.launch(PermissionManager.RUNTIME_PERMISSIONS.toTypedArray())
                }
            )
        }

        // 2. Notification listener system bridge
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PermissionControlCard(
                    title = tr("صلاحية رصد الإشعارات (Notification Access)", "Notification Listener Access"),
                    description = tr(
                        "تسمح للتطبيق بقراءة إشعارات واتساب، المكالمات الفائتة، والرسائل النصية لحفظ الأرقام الجديدة بدون أي أذونات خطيرة.",
                        "Allows safe notification capture governed by the independent per-app controls below."
                    ),
                    isGranted = notifGranted,
                    onClick = {
                        PermissionManager.openNotificationListenerSettings(context)
                    }
                )
                if (notifGranted) {
                    OutlinedButton(
                        onClick = {
                            val ok = viewModel.rebindNotificationListener()
                            Toast.makeText(
                                context,
                                if (ok) "تم إرسال طلب إعادة تنشيط رصد الإشعارات" else "تعذر إعادة التنشيط حالياً",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_rebind_notification_listener")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "إعادة تنشيط خدمة رصد الإشعارات",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // 3. Safe Call Screening role (replaces READ_CALL_LOG / READ_PHONE_STATE)
        item {
            PermissionControlCard(
                title = tr("خدمة فرز المكالمات الآمنة (Call Screening)", "Safe Call Screening Role"),
                description = tr(
                    "البديل الرسمي الآمن لالتقاط أرقام المكالمات الواردة بدون الحاجة لأذونات سجل المكالمات أو حالة الهاتف.",
                    "Official safe Android alternative for detecting incoming numbers without Call Log or Phone State permissions."
                ),
                isGranted = callScreeningGranted,
                onClick = {
                    val roleIntent = PermissionManager.createCallScreeningRoleIntent(context)
                    if (roleIntent != null) {
                        try {
                            callScreeningLauncher.launch(roleIntent)
                        } catch (_: Exception) {
                            PermissionManager.openDefaultAppsSettings(context)
                        }
                    } else {
                        PermissionManager.openDefaultAppsSettings(context)
                    }
                }
            )
        }

        // Section Header: Per-app independent WhatsApp & WhatsApp Business separation
        item {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    text = tr("التخصيص المستقل لتطبيقات واتساب", "Independent WhatsApp App Controls"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tr(
                        "يعمل كل تطبيق بمعزل كامل عن الآخر في رصد الإشعارات والسجلات.",
                        "Each app runs completely isolated from the other in notification monitoring and logs."
                    ),
                    fontSize = 11.sp,
                    color = Color.Gray
                )
            }
        }

        // Independent WhatsApp (com.whatsapp) card
        item {
            WhatsAppAppControlCard(
                title = tr("واتساب (WhatsApp)", "WhatsApp"),
                packageId = WhatsAppMonitoringConfig.PKG_WHATSAPP,
                accentColor = Color(0xFF10B981),
                icon = Icons.Default.ChatBubble,
                isInstalled = waInstalled,
                systemNotifGranted = notifGranted,
                notifMonitoringEnabled = waNotifEnabled,
                onToggleNotifMonitoring = { viewModel.toggleWhatsAppNotificationMonitoring() },
                onOpenAppNotifSettings = {
                    val opened = WhatsAppMonitoringConfig.openAppNotificationSettings(
                        context,
                        WhatsAppMonitoringConfig.PKG_WHATSAPP
                    )
                    if (!opened) {
                        Toast.makeText(
                            context,
                            trText(appLanguage, "تعذر فتح إعدادات التطبيق", "Unable to open app settings"),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onOpenSystemNotifAccess = {
                    PermissionManager.openNotificationListenerSettings(context)
                },
                cardTestTag = "whatsapp_customization_card",
                notifSwitchTestTag = "switch_whatsapp_notif",
                appSettingsButtonTestTag = "btn_whatsapp_app_notif_settings"
            )
        }

        // Independent WhatsApp Business (com.whatsapp.w4b) card
        item {
            WhatsAppAppControlCard(
                title = tr("واتساب الأعمال (WhatsApp Business)", "WhatsApp Business"),
                packageId = WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS,
                accentColor = Color(0xFF0284C7),
                icon = Icons.Default.Storefront,
                isInstalled = w4bInstalled,
                systemNotifGranted = notifGranted,
                notifMonitoringEnabled = w4bNotifEnabled,
                onToggleNotifMonitoring = { viewModel.toggleWhatsAppBusinessNotificationMonitoring() },
                onOpenAppNotifSettings = {
                    val opened = WhatsAppMonitoringConfig.openAppNotificationSettings(
                        context,
                        WhatsAppMonitoringConfig.PKG_WHATSAPP_BUSINESS
                    )
                    if (!opened) {
                        Toast.makeText(
                            context,
                            trText(appLanguage, "تعذر فتح إعدادات التطبيق", "Unable to open app settings"),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onOpenSystemNotifAccess = {
                    PermissionManager.openNotificationListenerSettings(context)
                },
                cardTestTag = "whatsapp_business_customization_card",
                notifSwitchTestTag = "switch_whatsapp_business_notif",
                appSettingsButtonTestTag = "btn_whatsapp_business_app_notif_settings"
            )
        }

        // Additional safe channels via NotificationListener (Calls & SMS)
        item {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    text = "قنوات الرصد الإضافية الآمنة (بدون أذونات خطيرة)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "تعمل عبر صلاحية الإشعارات بأمان تام لالتقاط المكالمات الفائتة والرسائل النصية (SMS).",
                    fontSize = 11.sp,
                    color = Color.Gray
                )
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "إشعارات المكالمات والمكالمات الفائتة",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "يلتقط الأرقام غير المحفوظة من إشعارات تطبيق الهاتف تلقائياً.",
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = callNotifEnabled,
                            onCheckedChange = { viewModel.toggleCallNotificationMonitoring() },
                            modifier = Modifier.testTag("switch_call_notif")
                        )
                    }
                    Divider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "إشعارات الرسائل النصية (SMS)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "يلتقط الأرقام غير المحفوظة من إشعارات تطبيق الرسائل النصية تلقائياً.",
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = smsNotifEnabled,
                            onCheckedChange = { viewModel.toggleSmsNotificationMonitoring() },
                            modifier = Modifier.testTag("switch_sms_notif")
                        )
                    }
                }
            }
        }

        // Scroll-capture Accessibility Service section (optional, strictly scoped to WhatsApp & WhatsApp Business)
        item {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    text = "الحفظ أثناء التمرير داخل واتساب (اختياري)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "يلتقط أرقام العملاء غير المحفوظة أثناء تمرير قوائم المحادثات أو أعضاء المجموعات داخل واتساب وواتساب الأعمال فقط.",
                    fontSize = 11.sp,
                    color = Color.Gray
                )
            }
        }

        item {
            val isScrollActive = accessibilityGranted && scrollCaptureEnabled
            val statusColor = when {
                isScrollActive -> Color(0xFF10B981)
                accessibilityGranted && !scrollCaptureEnabled -> Color(0xFF64748B)
                else -> Color(0xFFF59E0B)
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scroll_capture_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "خدمة الحفظ أثناء التمرير",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = when {
                                    isScrollActive -> "مفعّلة وتعمل داخل واتساب وواتساب الأعمال فقط"
                                    accessibilityGranted && !scrollCaptureEnabled -> "الصلاحية مفعّلة — التمرير متوقف مؤقتاً"
                                    else -> "غير مفعّلة من إعدادات إمكانية الوصول بالنظام"
                                },
                                fontSize = 11.sp,
                                color = statusColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = scrollCaptureEnabled,
                            onCheckedChange = { viewModel.toggleScrollCaptureMaster() },
                            modifier = Modifier.testTag("switch_scroll_capture_master")
                        )
                    }

                    Divider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "التمرير في واتساب (WhatsApp)",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = waAccessEnabled,
                            onCheckedChange = { viewModel.toggleWhatsAppAccessMonitoring() },
                            enabled = scrollCaptureEnabled,
                            modifier = Modifier.testTag("switch_whatsapp_access")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "التمرير في واتساب الأعمال (Business)",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = w4bAccessEnabled,
                            onCheckedChange = { viewModel.toggleWhatsAppBusinessAccessMonitoring() },
                            enabled = scrollCaptureEnabled,
                            modifier = Modifier.testTag("switch_whatsapp_business_access")
                        )
                    }

                    Button(
                        onClick = { showAccessibilityDisclosure = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_enable_accessibility_scroll")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SettingsAccessibility,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (accessibilityGranted) {
                                "إدارة صلاحية إمكانية الوصول"
                            } else {
                                "تفعيل الحفظ أثناء التمرير"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bulk_capture_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "الالتقاط السريع للجملة (إضافة مساعدة)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "لصق نص، مشاركة مباشرة، أو استيراد ملف دردشة واتساب",
                                fontSize = 11.sp,
                                color = Color(0xFF10B981),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.GroupAdd,
                            contentDescription = null,
                            tint = Color(0xFF10B981)
                        )
                    }

                    Text(
                        text = "• الصق أي رسالة أو قائمة أرقام من واتساب لاستخراج وحفظ جميع الأرقام الجديدة دفعة واحدة.\n• شارك رسالة أو تصدير محادثة من واتساب مباشرةً إلى التطبيق.\n• استورد ملفات الدردشة (.txt / .zip / .vcf / .csv) دون أي صلاحيات تخزين.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                        lineHeight = 18.sp
                    )

                    Button(
                        onClick = { viewModel.openBulkImportDialog() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("btn_open_bulk_capture")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "فتح أداة الالتقاط السريع",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.SettingsAccessibility,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "تفعيل الحفظ أثناء التمرير",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• تعمل هذه الخدمة حصراً داخل واتساب وواتساب الأعمال فقط لالتقاط وحفظ أرقام الهواتف غير المحفوظة الظاهرة على الشاشة أثناء التمرير.",
                        fontSize = 13.sp
                    )
                    Text(
                        text = "• لا تصل الخدمة إلى أي تطبيقات أخرى أو كلمات مرور، ولا تقوم بأي نقرات أو إيماءات نيابةً عنك.",
                        fontSize = 13.sp
                    )
                    Text(
                        text = "• تنبيه مهم: على أندرويد 13 فأحدث قد يظهر خيار الإعدادات مقيداً؛ افتح (معلومات التطبيق ← القائمة ⋮ ← السماح بالإعدادات المقيدة) ثم عد لتفعيل «الحفظ أثناء التمرير (الأحمدي)».",
                        fontSize = 12.sp,
                        color = Color(0xFFF59E0B)
                    )
                    Text(
                        text = "• كما قد يظهر تحذير من Play Protect عند التثبيت من خارج متجر Google Play.",
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAccessibilityDisclosure = false
                        PermissionManager.openAccessibilitySettings(context)
                    },
                    modifier = Modifier.testTag("btn_confirm_open_accessibility")
                ) {
                    Text("موافق وفتح الإعدادات")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAccessibilityDisclosure = false },
                    modifier = Modifier.testTag("btn_cancel_accessibility_disclosure")
                ) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
fun WhatsAppAppControlCard(
    title: String,
    packageId: String,
    accentColor: Color,
    icon: ImageVector,
    isInstalled: Boolean,
    systemNotifGranted: Boolean,
    notifMonitoringEnabled: Boolean,
    onToggleNotifMonitoring: () -> Unit,
    onOpenAppNotifSettings: () -> Unit,
    onOpenSystemNotifAccess: () -> Unit,
    cardTestTag: String,
    notifSwitchTestTag: String,
    appSettingsButtonTestTag: String
) {
    val activeNotif = systemNotifGranted && notifMonitoringEnabled

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = accentColor.copy(alpha = 0.28f),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag(cardTestTag)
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
                            .background(accentColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(imageVector = icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(text = title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            text = packageId,
                            fontSize = 10.sp,
                            color = Color.Gray,
                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isInstalled) accentColor.copy(alpha = 0.15f)
                            else Color.Gray.copy(alpha = 0.15f)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isInstalled) tr("مثبت", "Installed") else tr("غير مثبت", "Not Installed"),
                        color = if (isInstalled) accentColor else Color.Gray,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Divider(color = Color.Gray.copy(alpha = 0.15f))
            Spacer(modifier = Modifier.height(10.dp))

            // Independent notification monitoring toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = tr("رصد الإشعارات", "Notification Monitoring"), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                activeNotif -> tr("• نشط", "• Active")
                                !notifMonitoringEnabled -> tr("• متوقف يدوياً", "• Paused")
                                else -> tr("• بانتظار إذن النظام", "• Awaiting Permission")
                            },
                            fontSize = 10.sp,
                            color = when {
                                activeNotif -> Color(0xFF10B981)
                                !notifMonitoringEnabled -> Color.Gray
                                else -> Color(0xFFF59E0B)
                            }
                        )
                    }
                    Text(
                        text = tr(
                            "حفظ الأرقام المجهولة من إشعارات هذا التطبيق فقط.",
                            "Save unknown numbers from this app's notifications only."
                        ),
                        fontSize = 10.sp,
                        color = Color.Gray
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = notifMonitoringEnabled,
                    onCheckedChange = { onToggleNotifMonitoring() },
                    modifier = Modifier.testTag(notifSwitchTestTag)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenAppNotifSettings,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag(appSettingsButtonTestTag)
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = accentColor
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tr("إشعارات التطبيق", "App Notifications"),
                        fontSize = 12.sp,
                        color = accentColor
                    )
                }
                if (!systemNotifGranted) {
                    Button(
                        onClick = onOpenSystemNotifAccess,
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = tr("منح إذن الرصد", "Grant Access"), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionControlCard(
    title: String,
    description: String,
    isGranted: Boolean,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isGranted) Color(0xFF10B981).copy(alpha = 0.15f) else Color(0xFFF59E0B).copy(alpha = 0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isGranted) tr("مفعل", "Enabled") else tr("معطل", "Disabled"),
                        color = if (isGranted) Color(0xFF10B981) else Color(0xFFF59E0B),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(text = description, fontSize = 11.sp, color = Color.Gray, lineHeight = 16.sp)
            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isGranted) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
                    contentColor = if (isGranted) MaterialTheme.colorScheme.onSurfaceVariant else Color.White
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            ) {
                Icon(
                    imageVector = if (isGranted) Icons.Default.Check else Icons.Default.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = if (isGranted) tr("ممنوح بالفعل", "Already Granted") else tr("تعديل الإعداد الآن", "Configure Now"), fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun SettingsScreen(
    viewModel: CrmViewModel,
    subscriptionViewModel: SubscriptionViewModel
) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val darkTheme by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val contactPrefix by viewModel.contactNamePrefix.collectAsStateWithLifecycle()
    val nextCustomerId by viewModel.nextCustomerId.collectAsStateWithLifecycle()
    val existingContactsNamingMode by viewModel.existingContactsNamingMode.collectAsStateWithLifecycle()
    val savedContactsRenameScope by viewModel.savedContactsRenameScope.collectAsStateWithLifecycle()
    val isRenamingMismatched by viewModel.isRenamingMismatchedContacts.collectAsStateWithLifecycle()
    var showAdvancedSettings by remember { mutableStateOf(false) }

    fun showBatchRenameResultToast(result: RenameMismatchedResult) {
        val message = when (result.status) {
            RenameMismatchedStatus.MISSING_PERMISSIONS -> trText(
                appLanguage,
                "يرجى منح صلاحيات قراءة وتعديل جهات الاتصال أولاً",
                "Please grant Contacts read/write permissions first"
            )
            RenameMismatchedStatus.QUOTA_REACHED -> trText(
                appLanguage,
                "تمت إعادة تسمية ${result.renamedCount} جهة وتوقف عند بلوغ حد الباقة",
                "Renamed ${result.renamedCount} contacts before reaching plan limit"
            )
            RenameMismatchedStatus.SUCCESS -> if (result.renamedCount > 0) {
                trText(
                    appLanguage,
                    "تمت إعادة تسمية ${result.renamedCount} جهة اتصال مخالفة للصيغة",
                    "Renamed ${result.renamedCount} mismatched contacts to app format"
                )
            } else {
                trText(
                    appLanguage,
                    "جميع الأرقام المحفوظة تطابق الصيغة الحالية بالفعل",
                    "All saved contacts already match the app format"
                )
            }
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    val activeSubscription by subscriptionViewModel.activeSubscription.collectAsStateWithLifecycle()
    val freeAccessState by subscriptionViewModel.freeAccessState.collectAsStateWithLifecycle()
    val dbStatus by subscriptionViewModel.dbConnectionStatus.collectAsStateWithLifecycle()
    val isRefreshingDb by subscriptionViewModel.isRefreshingIdentity.collectAsStateWithLifecycle()
    val nowMillis by subscriptionViewModel.nowMillis.collectAsStateWithLifecycle()
    val boundRecoveryContact by subscriptionViewModel.boundRecoveryContact.collectAsStateWithLifecycle()
    val startupAccountPromptDismissed by subscriptionViewModel.startupAccountPromptDismissed.collectAsStateWithLifecycle()
    val isSubmittingStartupAccount by subscriptionViewModel.isSubmittingStartupAccount.collectAsStateWithLifecycle()
    val startupAccountError by subscriptionViewModel.startupAccountError.collectAsStateWithLifecycle()
    val startupAccountConflictDetected by subscriptionViewModel.startupAccountConflictDetected.collectAsStateWithLifecycle()
    val startupAccountPromptDeferredForSession by subscriptionViewModel.startupAccountPromptDeferredForSession.collectAsStateWithLifecycle()
    val identitySnapshot by subscriptionViewModel.identitySnapshot.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Fixed Auto-Save Contact Naming Prefix Card
        item {
            var prefixInput by remember(contactPrefix) { mutableStateOf(contactPrefix) }
            val previewName = AppPreferences.formatContactName(prefixInput, nextCustomerId)

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Badge,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("الاسم الثابت لحفظ الجهات تلقائياً", "Auto-Save Contact Name Prefix"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = tr(
                                    "اختر صيغة جاهزة أو اكتب الاسم الذي يُسبق به الرقم التسلسلي عند حفظ كل جهة اتصال جديدة.",
                                    "Pick a preset or type your custom fixed prefix placed before the sequence number."
                                ),
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Preset quick options ("عميل", "عميل جديد", "زبون")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AppPreferences.PRESET_CONTACT_PREFIXES.forEach { preset ->
                            val isSelected = prefixInput.trim() == preset
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    prefixInput = preset
                                    val saved = viewModel.updateContactNamePrefix(preset)
                                    Toast.makeText(
                                        context,
                                        trText(
                                            appLanguage,
                                            "تم اعتماد الاسم الثابت: $saved",
                                            "Contact prefix updated: $saved"
                                        ),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                label = {
                                    Text(
                                        text = preset,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                modifier = Modifier.testTag("prefix_preset_${preset.replace(" ", "_")}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = prefixInput,
                        onValueChange = { prefixInput = it },
                        label = { Text(tr("الاسم الثابت المخصص", "Custom Prefix")) },
                        placeholder = { Text(tr("مثال: عميل أو عميل جديد أو زبون", "مثال: عميل أو عميل جديد أو زبون")) },
                        singleLine = true,
                        trailingIcon = {
                            if (prefixInput.isNotEmpty()) {
                                IconButton(onClick = { prefixInput = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = tr("مسح النص", "Clear text")
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("contact_prefix_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = Color.Gray.copy(alpha = 0.4f)
                        )
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr("معاينة الجهة القادمة:", "Next contact preview:"),
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                            Text(
                                text = previewName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("contact_prefix_preview")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = {
                            val saved = viewModel.updateContactNamePrefix(prefixInput)
                            prefixInput = saved
                            Toast.makeText(
                                context,
                                trText(
                                    appLanguage,
                                    "تم حفظ الاسم الثابت ($saved) بنجاح",
                                    "Contact prefix saved ($saved)"
                                ),
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_contact_prefix_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tr("حفظ الاسم الثابت", "Save Contact Prefix"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        // WhatsApp App Updates Channel Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_updates_channel_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF10B981).copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Campaign,
                                contentDescription = "قناة تحديثات التطبيق",
                                tint = Color(0xFF10B981)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "متابعة تحديثات التطبيق",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "قناة ${SubscriptionConstants.UPDATES_WHATSAPP_CHANNEL_NAME} على واتساب",
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val opened = SubscriptionConstants.openUpdatesChannel(context)
                                if (!opened) {
                                    Toast.makeText(
                                        context,
                                        "تم نسخ رابط القناة: ${SubscriptionConstants.UPDATES_WHATSAPP_CHANNEL_URL}",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF10B981),
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("open_updates_channel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "متابعة قناة ${SubscriptionConstants.UPDATES_WHATSAPP_CHANNEL_NAME}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        OutlinedIconButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(
                                    android.content.ClipData.newPlainText(
                                        SubscriptionConstants.UPDATES_WHATSAPP_CHANNEL_NAME,
                                        SubscriptionConstants.UPDATES_WHATSAPP_CHANNEL_URL
                                    )
                                )
                                Toast.makeText(
                                    context,
                                    "تم نسخ رابط قناة التحديثات",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("copy_updates_channel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "نسخ رابط قناة التحديثات",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Collapsible Advanced Options Header
        item {
            val chevronRotation by animateFloatAsState(
                targetValue = if (showAdvancedSettings) 180f else 0f,
                label = "advanced_settings_chevron"
            )
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(
                            alpha = if (showAdvancedSettings) 0.45f else 0.18f
                        ),
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { showAdvancedSettings = !showAdvancedSettings }
                    .testTag("advanced_settings_toggle")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("خيارات متقدمة", "Advanced Options"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (showAdvancedSettings) {
                                tr("اضغط لإخفاء الإعدادات المتقدمة", "Tap to hide advanced settings")
                            } else {
                                tr("اضغط لإظهار بقية الإعدادات", "Tap to show all other settings")
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = tr("توسيع أو طي الخيارات المتقدمة", "Expand or collapse advanced options"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.rotate(chevronRotation)
                    )
                }
            }
        }

        if (showAdvancedSettings) {
            // Subscription / Free Tier Status Card
            item {
                if (activeSubscription != null && !activeSubscription!!.isExpired(nowMillis)) {
                    SubscriptionStatusCard(
                        info = activeSubscription,
                        nowMillis = nowMillis
                    )
                } else {
                    FreeUsageStatusCard(
                        freeState = freeAccessState,
                        onActivateCodeClick = {
                            viewModel.navigateTo(Screen.SUBSCRIPTION_GATE)
                        }
                    )
                }
            }
            if (dbStatus !is gamalprojects.autosavecontactscrm.akramalahmadi.repositories.DbConnectionStatus.Checking) {
                item {
                    ServerConnectionBadgeCard(
                        dbStatus = dbStatus,
                        isBusy = isRefreshingDb,
                        onRetrySync = {
                            subscriptionViewModel.syncConnectionAndUserData(onAutoUnlocked = {
                                Toast.makeText(
                                    context,
                                    trText(appLanguage, "تم تفعيل اشتراكك بنجاح!", "Subscription activated successfully!"),
                                    Toast.LENGTH_SHORT
                                ).show()
                            })
                        }
                    )
                }
            }

            // Account Security Contact (Email or Mobile + Country Code): editable if not saved yet, read-only once saved
            item {
                AccountRecoveryContactSettingsCard(
                    boundRecoveryContact = boundRecoveryContact,
                    startupPromptDismissed = startupAccountPromptDismissed,
                    errorMessage = startupAccountError,
                    isSubmitting = isSubmittingStartupAccount,
                    onInputChanged = { subscriptionViewModel.clearStartupAccountError() },
                    onSubmit = { isEmail, email, countryCode, phone ->
                        subscriptionViewModel.submitStartupRecoveryAccount(
                            isEmailMode = isEmail,
                            emailInput = email,
                            countryCodeInput = countryCode,
                            phoneInput = phone,
                            onDeferredOffline = { reason ->
                                Toast.makeText(
                                    context,
                                    trText(
                                        appLanguage,
                                        reason,
                                        "No internet connection. App access is allowed, and your phone number will NOT be saved locally until verified online."
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            onAccountAlreadyExists = { reason, _ ->
                                Toast.makeText(
                                    context,
                                    trText(appLanguage, reason, "Phone number already in use. Enter your secret recovery code."),
                                    Toast.LENGTH_LONG
                                ).show()
                                viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                            }
                        ) { synced ->
                            Toast.makeText(
                                context,
                                trText(
                                    appLanguage,
                                    if (synced) "تم التحقق من الحساب وحفظه وتأمينه بنجاح."
                                    else "تم الحفظ.",
                                    if (synced) "Account recovery contact verified, saved & secured."
                                    else "Saved."
                                ),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    showRecoveryAction = startupAccountConflictDetected,
                    onNavigateToRecovery = {
                        subscriptionViewModel.prepareRecoveryHandoffFromConflict()
                        subscriptionViewModel.clearStartupAccountError()
                        viewModel.navigateTo(Screen.IDENTITY_RECOVERY)
                    },
                    startupPromptDeferredOffline = startupAccountPromptDeferredForSession
                )
            }

            // Subscription Details & Account Recovery Quick Access Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("إدارة الحساب واستعادة الاشتراك", "Subscription & Account Recovery"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = tr(
                                        "عرض سجل الاشتراك والتواريخ أو استعادة الحساب عبر رقم الجوال وكود الاستعادة.",
                                        "View subscription timeline or recover your account via phone number and recovery code."
                                    ),
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                        }

                        if (identitySnapshot.userId.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_user_id_card")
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
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                        )
                                        Text(
                                            text = identitySnapshot.userId,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.primary,
                                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                                            modifier = Modifier.testTag("settings_user_id_text")
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("User ID", identitySnapshot.userId))
                                            Toast.makeText(
                                                context,
                                                trText(appLanguage, "تم نسخ معرف المستخدم: ${identitySnapshot.userId}", "Copied User ID: ${identitySnapshot.userId}"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("settings_copy_user_id_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = tr("نسخ معرف المستخدم", "Copy user ID"),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Button(
                            onClick = { viewModel.navigateTo(Screen.SUBSCRIPTION_DETAILS) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_subscription_details_button")
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr("تفاصيل اشتراكي", "My Subscription"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        /*
                         * تم تعليق زر الشاشة المستقلة لكود الاستعادة فقط لصالح شاشة الاستعادة عبر الإيميل أو الجوال.
                        OutlinedButton(
                            onClick = { viewModel.navigateTo(Screen.ACCOUNT_RECOVERY) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_account_recovery_button")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr("استعادة الحساب", "Recover Account"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        */

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = { viewModel.navigateTo(Screen.IDENTITY_RECOVERY) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("settings_identity_recovery_button")
                        ) {
                            Icon(Icons.Default.ManageAccounts, contentDescription = null, modifier = Modifier.size(18.dp))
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

            // Appearance (Light / Dark Mode) & Language (Arabic / English) Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (darkTheme) Icons.Default.DarkMode else Icons.Default.LightMode,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = tr("إعدادات المظهر", "Appearance"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Light / Dark Mode Switch & Quick Chips
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("مظهر التطبيق", "Theme Mode"),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = if (darkTheme) {
                                        tr("الوضع الليلي", "Dark Mode")
                                    } else {
                                        tr("الوضع النهاري", "Light Mode")
                                    },
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                            Switch(
                                checked = darkTheme,
                                onCheckedChange = { viewModel.setDarkMode(it) },
                                modifier = Modifier.testTag("switch_dark_mode")
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilterChip(
                                selected = !darkTheme,
                                onClick = { viewModel.setDarkMode(false) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.LightMode,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tr("نهاري", "Light Mode"),
                                        fontSize = 12.sp,
                                        fontWeight = if (!darkTheme) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("theme_light_option")
                            )
                            FilterChip(
                                selected = darkTheme,
                                onClick = { viewModel.setDarkMode(true) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.DarkMode,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tr("ليلي", "Dark Mode"),
                                        fontSize = 12.sp,
                                        fontWeight = if (darkTheme) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("theme_dark_option")
                            )
                        }
                    }
                }
            }

            // Existing Saved Contacts (Phonebook / WhatsApp) Naming Policy Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.testTag("existing_contacts_naming_policy_card")
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContactPhone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr(
                                        "الأرقام المحفوظة مسبقاً في الهاتف وواتساب",
                                        "Already-Saved Phone & WhatsApp Contacts"
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = tr(
                                        "تحديد ما إذا كان التطبيق يعيد تسمية الجهات المحفوظة بأسماء تخالف الصيغة المحددة أو يكتفي بالجهات الجديدة فقط.",
                                        "Choose whether to rename already-saved contacts whose names differ from the app format or handle new unsaved contacts only."
                                    ),
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        val isNewOnly = existingContactsNamingMode == ExistingContactsNamingMode.NEW_ONLY
                        val isRenameMismatched = existingContactsNamingMode == ExistingContactsNamingMode.RENAME_MISMATCHED

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isNewOnly) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isNewOnly) 1.5.dp else 1.dp,
                                    color = if (isNewOnly) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.Gray.copy(alpha = 0.25f)
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.setExistingContactsNamingMode(ExistingContactsNamingMode.NEW_ONLY)
                                }
                                .testTag("existing_naming_mode_new_only")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isNewOnly,
                                    onClick = {
                                        viewModel.setExistingContactsNamingMode(ExistingContactsNamingMode.NEW_ONLY)
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr(
                                            "الاكتفاء بجهات الاتصال الجديدة غير المحفوظة مسبقاً",
                                            "New unsaved contacts only"
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = tr(
                                            "الإبقاء على أسماء الأرقام المحفوظة مسبقاً كما هي دون أي تعديل.",
                                            "Leave existing saved contact names in your phonebook and WhatsApp untouched."
                                        ),
                                        fontSize = 11.sp,
                                        color = Color.Gray
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isRenameMismatched) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isRenameMismatched) 1.5.dp else 1.dp,
                                    color = if (isRenameMismatched) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        Color.Gray.copy(alpha = 0.25f)
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.setExistingContactsNamingMode(ExistingContactsNamingMode.RENAME_MISMATCHED)
                                }
                                .testTag("existing_naming_mode_rename_mismatched")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isRenameMismatched,
                                    onClick = {
                                        viewModel.setExistingContactsNamingMode(ExistingContactsNamingMode.RENAME_MISMATCHED)
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tr(
                                            "إعادة تسمية المحفوظة المخالفة لصيغة التطبيق",
                                            "Rename saved contacts differing from app format"
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = tr(
                                            "تحديث أسماء الأرقام المحفوظة مسبقاً التي تخالف الصيغة ($contactPrefix #) إلى صيغة التطبيق تلقائياً.",
                                            "Automatically rename saved contacts whose names don't match '$contactPrefix #' to the app format."
                                        ),
                                        fontSize = 11.sp,
                                        color = Color.Gray
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = isRenameMismatched) {
                            SavedContactsRenameScopeSection(
                                contactPrefix = contactPrefix,
                                selectedScope = savedContactsRenameScope,
                                isRenamingMismatched = isRenamingMismatched,
                                onSelectScope = { viewModel.setSavedContactsRenameScope(it) },
                                onRenameNowClick = {
                                    viewModel.renameMismatchedSavedContactsNow { result ->
                                        showBatchRenameResultToast(result)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            // Cloud Contacts Sync & Internet Usage Permission (strictly opt-in, OFF by default)
            item {
                val cloudSyncEnabled by subscriptionViewModel.cloudSyncEnabled.collectAsStateWithLifecycle()
                val isManualSyncing by subscriptionViewModel.isManualSyncingContacts.collectAsStateWithLifecycle()
                var showSyncPermissionDialog by remember { mutableStateOf(false) }

                if (showSyncPermissionDialog) {
                    AlertDialog(
                        onDismissRequest = { showSyncPermissionDialog = false },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.CloudUpload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        title = {
                            Text(
                                text = tr("إذن مزامنة العملاء مع السحابة", "Cloud Contacts Sync Permission"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        },
                        text = {
                            Text(
                                text = tr(
                                    "عند السماح، سيقوم التطبيق برفع جهات الاتصال المحفوظة إلى الخادم السحابي عند التفعيل وبشكل دوري مخفف (كل 15 دقيقة على الأكثر عند توفر الإنترنت)، مما قد يستهلك بعضاً من باقة البيانات. هل تسمح بذلك؟",
                                    "If allowed, saved contacts will be uploaded to the cloud server on demand and at most every 15 minutes while connected, which may use mobile data. Do you allow this?"
                                ),
                                fontSize = 13.sp,
                                lineHeight = 20.sp
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    showSyncPermissionDialog = false
                                    subscriptionViewModel.syncContactsNowWithPermission(enableAutoSync = true) { ok ->
                                        Toast.makeText(
                                            context,
                                            if (ok) {
                                                trText(appLanguage, "تم تفعيل المزامنة ورفع جهات الاتصال بنجاح", "Sync enabled and contacts uploaded")
                                            } else {
                                                trText(appLanguage, "تم تفعيل الإذن؛ ستتم المزامنة عند توفر الاتصال", "Permission enabled; sync will run when connected")
                                            },
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("confirm_enable_cloud_sync_button")
                            ) {
                                Text(tr("السماح والتفعيل", "Allow & Enable"), fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = {
                                        showSyncPermissionDialog = false
                                        subscriptionViewModel.syncContactsNowWithPermission(enableAutoSync = false) { ok ->
                                            Toast.makeText(
                                                context,
                                                if (ok) {
                                                    trText(appLanguage, "تمت المزامنة هذه المرة فقط بنجاح", "Synced once successfully")
                                                } else {
                                                    trText(appLanguage, "تعذرت المزامنة حالياً، تحقق من الاتصال", "Sync failed; check connection")
                                                },
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("sync_once_only_button")
                                ) {
                                    Text(tr("مرة واحدة فقط", "Once Only"))
                                }
                                TextButton(
                                    onClick = { showSyncPermissionDialog = false },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("cancel_cloud_sync_dialog_button")
                                ) {
                                    Text(tr("إلغاء", "Cancel"))
                                }
                            }
                        }
                    )
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cloud_sync_settings_card")
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF0284C7).copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = tr("مزامنة السحابة", "Cloud Sync"),
                                    tint = Color(0xFF0284C7)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("المزامنة السحابية واستهلاك الإنترنت", "Cloud Sync & Data Usage"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = if (cloudSyncEnabled) {
                                        tr("مفعّلة بإذنك (مخففة لتوفير الإنترنت)", "Enabled with your permission (data-saving)")
                                    } else {
                                        tr("متوقفة لتوفير باقة الإنترنت وحفظ البيانات محلياً", "Paused to save data and keep contacts local")
                                    },
                                    fontSize = 11.sp,
                                    color = if (cloudSyncEnabled) Color(0xFF10B981) else Color.Gray
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("السماح برفع جهات الاتصال للسحابة", "Allow Cloud Contacts Upload"),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = tr(
                                        "لا يتم رفع أي قائمة عملاء تلقائياً إلا بعد موافقتك وتفعيل هذا الخيار.",
                                        "No contact list is uploaded automatically unless you grant permission here."
                                    ),
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = cloudSyncEnabled,
                                onCheckedChange = { wantEnable ->
                                    if (wantEnable) {
                                        showSyncPermissionDialog = true
                                    } else {
                                        subscriptionViewModel.setCloudSyncEnabled(false)
                                        Toast.makeText(
                                            context,
                                            trText(appLanguage, "تم إيقاف المزامنة السحابية لتوفير الإنترنت", "Cloud sync paused to save mobile data"),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier.testTag("switch_cloud_contacts_sync")
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = {
                                if (cloudSyncEnabled) {
                                    subscriptionViewModel.syncContactsNowWithPermission(enableAutoSync = false) { ok ->
                                        Toast.makeText(
                                            context,
                                            if (ok) {
                                                trText(appLanguage, "تمت مزامنة جهات الاتصال بنجاح", "Contacts synced successfully")
                                            } else {
                                                trText(appLanguage, "تعذرت المزامنة حالياً، تحقق من الاتصال", "Sync failed; check connection")
                                            },
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                } else {
                                    showSyncPermissionDialog = true
                                }
                            },
                            enabled = !isManualSyncing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("manual_cloud_sync_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            if (isManualSyncing) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(tr("جاري المزامنة...", "Syncing..."), fontWeight = FontWeight.Bold)
                            } else {
                                Icon(imageVector = Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(tr("مزامنة العملاء الآن", "Sync Contacts Now"), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Custom Local Export Folder Location (zero-permission SAF OpenDocumentTree)
            item {
                val exportFolderUri by viewModel.exportFolderUri.collectAsStateWithLifecycle()
                val exportFolderLabel by viewModel.exportFolderLabel.collectAsStateWithLifecycle()
                val folderPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) {
                        viewModel.setExportFolder(uri)
                        Toast.makeText(
                            context,
                            trText(appLanguage, "تم حفظ مجلد التصدير بنجاح", "Export folder saved successfully"),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_folder_settings_card")
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF0F766E).copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = tr("مجلد التصدير", "Export Folder"),
                                    tint = Color(0xFF0F766E)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("مكان حفظ ملفات التصدير", "Export Folder Location"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = tr(
                                        "اختر مجلداً محلياً لحفظ ملفات Excel وCSV وvCard مباشرةً",
                                        "Choose a local folder for direct Excel, CSV, and vCard exports"
                                    ),
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (!exportFolderUri.isNullOrBlank() && !exportFolderLabel.isNullOrBlank()) {
                                    tr("المسار المحدد: $exportFolderLabel", "Selected folder: $exportFolderLabel")
                                } else {
                                    tr(
                                        "المسار الحالي: الافتراضي (سيُطلب اختيار المكان عند كل تصدير)",
                                        "Current path: Default (ask where to save on each export)"
                                    )
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("export_folder_current_path")
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    try {
                                        folderPickerLauncher.launch(null)
                                    } catch (_: Exception) {
                                        Toast.makeText(
                                            context,
                                            trText(appLanguage, "تعذر فتح منتقي المجلدات على هذا الجهاز", "Unable to open folder picker on this device"),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F766E)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("choose_export_folder_button")
                            ) {
                                Icon(imageVector = Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (exportFolderUri.isNullOrBlank()) {
                                        tr("اختيار مجلد محلي", "Choose Folder")
                                    } else {
                                        tr("تغيير المجلد", "Change Folder")
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (!exportFolderUri.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.clearExportFolder()
                                        Toast.makeText(
                                            context,
                                            trText(appLanguage, "تمت إعادة التعيين إلى المسار الافتراضي", "Reset to default export location"),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("reset_export_folder_button")
                                ) {
                                    Text(tr("الافتراضي", "Reset"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Push Name, Group Spam Filter, and Custom Group Isolation
            item {
                PushNameAndGroupSettingsCard(viewModel = viewModel)
            }

            // Blocklist & Exclusions
            item {
                BlocklistSettingsCard(viewModel = viewModel)
            }

            // One-Tap Purge & Rollback
            item {
                PurgeContactsSettingsCard(viewModel = viewModel)
            }

            // Versioning and info details
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = tr("التفاصيل القانونية وحالة الإصدار", "Version & Privacy Details"), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = tr("العلامة التجارية:", "Brand:"), fontSize = 12.sp, color = Color.Gray)
                            Text(
                                text = tr("الأحمدي", "Al-Ahmadi"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = tr("إصدار التطبيق:", "App Version:"), fontSize = 12.sp, color = Color.Gray)
                            Text(
                                text = tr("${BuildConfig.VERSION_NAME} (بناء مسجل)", "${BuildConfig.VERSION_NAME} (Production Build)"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = tr("ترخيص الاستخدام:", "License:"), fontSize = 12.sp, color = Color.Gray)
                            Text(text = tr("مفتوح المصدر (GPL)", "Open Source (GPL)"), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = tr("سياسة الخصوصية:", "Privacy Policy:"), fontSize = 12.sp, color = Color.Gray)
                            Text(
                                text = tr("الخصوصية محلية 100% (أوفلاين)", "100% Local Privacy (Offline)"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SavedContactsRenameScopeSection(
    contactPrefix: String,
    selectedScope: SavedContactsRenameScope,
    isRenamingMismatched: Boolean,
    onSelectScope: (SavedContactsRenameScope) -> Unit,
    onRenameNowClick: () -> Unit
) {
    val isAllSaved = selectedScope == SavedContactsRenameScope.ALL_SAVED
    val isIncomingOnly = selectedScope == SavedContactsRenameScope.INCOMING_ONLY

    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = tr("نطاق تغيير الأسماء المحفوظة:", "Saved Contacts Rename Scope:"),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isAllSaved) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .border(
                    width = if (isAllSaved) 1.5.dp else 1.dp,
                    color = if (isAllSaved) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        Color.Gray.copy(alpha = 0.25f)
                    },
                    shape = RoundedCornerShape(12.dp)
                )
                .clip(RoundedCornerShape(12.dp))
                .clickable { onSelectScope(SavedContactsRenameScope.ALL_SAVED) }
                .testTag("rename_scope_all_saved")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = isAllSaved,
                    onClick = { onSelectScope(SavedContactsRenameScope.ALL_SAVED) }
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("تغيير الأسماء المحفوظة", "Rename all saved contacts"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = tr(
                            "إعادة تسمية جميع الأرقام المحفوظة المخالفة للصيغة ($contactPrefix #) بالإضافة إلى أي تواصل جديد.",
                            "Rename all existing saved contacts differing from ($contactPrefix #) plus any new messages or calls."
                        ),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isIncomingOnly) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .border(
                    width = if (isIncomingOnly) 1.5.dp else 1.dp,
                    color = if (isIncomingOnly) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        Color.Gray.copy(alpha = 0.25f)
                    },
                    shape = RoundedCornerShape(12.dp)
                )
                .clip(RoundedCornerShape(12.dp))
                .clickable { onSelectScope(SavedContactsRenameScope.INCOMING_ONLY) }
                .testTag("rename_scope_incoming_only")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = isIncomingOnly,
                    onClick = { onSelectScope(SavedContactsRenameScope.INCOMING_ONLY) }
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr("فقط التي تراسلني من جديد", "Only contacts who message me again"),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = tr(
                            "الإبقاء على دليل الهاتف كما هو دون مسح جماعي، وتغيير اسم الجهة المحفوظة فقط عندما تراسلك أو تتصل بك من جديد.",
                            "Keep the phonebook untouched without bulk changes; rename a saved contact only when they message or call again."
                        ),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (isAllSaved) {
            Button(
                onClick = onRenameNowClick,
                enabled = !isRenamingMismatched,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("rename_mismatched_contacts_now_button")
            ) {
                if (isRenamingMismatched) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isRenamingMismatched) {
                        tr("جارٍ الفحص وإعادة التسمية...", "Scanning & Renaming...")
                    } else {
                        tr("فحص وإعادة تسمية الجهات المخالفة الآن", "Scan & Rename Mismatched Contacts Now")
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
        } else {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_scope_incoming_only_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.MarkChatRead,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = tr(
                            "مفعّل: لن يتم تعديل بقية الأرقام المحفوظة دفعة واحدة، وإنما تُحدَّث تسمية الجهة المخالفة عند مراسلتها أو اتصالها بك من جديد فقط.",
                            "Active: existing contacts will not be bulk-renamed; only contacts messaging or calling again will be renamed if mismatched."
                        ),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun PrefixChangedNamingPolicyDialog(
    newPrefix: String,
    onRenameAllSaved: () -> Unit,
    onRenameIncomingOnly: () -> Unit,
    onKeepNewOnly: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("prefix_changed_policy_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Badge,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("تم تغيير الصيغة الثابتة للحفظ", "Fixed Naming Format Updated"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = tr("الصيغة الجديدة: $newPrefix #", "New format: $newPrefix #"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = tr(
                        "اختر كيف تريد التعامل مع الأسماء المحفوظة مسبقاً عند تطبيق الصيغة الجديدة:",
                        "Choose how existing saved contacts should be handled with the new format:"
                    ),
                    fontSize = 12.sp,
                    color = Color.Gray
                )

                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .border(
                            width = 1.2.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onRenameAllSaved)
                        .testTag("prefix_dialog_rename_all_saved")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("تغيير الأسماء المحفوظة", "Rename all saved contacts"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = tr(
                                    "فحص وتحديث جميع الأرقام المحفوظة المخالفة للصيغة ($newPrefix #) الآن وتعديل أي تواصل جديد.",
                                    "Scan and rename all saved contacts differing from ($newPrefix #) now, plus any new interactions."
                                ),
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .border(
                            width = 1.2.dp,
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onRenameIncomingOnly)
                        .testTag("prefix_dialog_rename_incoming_only")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.MarkChatRead,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("فقط التي تراسلني من جديد", "Only contacts who message me again"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = tr(
                                    "عدم تغيير بقية الأرقام المحفوظة الآن، وإعادة تسمية الجهة المخالفة فقط عندما تراسلك أو تتصل بك من جديد.",
                                    "Keep existing contacts untouched now; rename a saved mismatched contact only when they message or call again."
                                ),
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .border(
                            width = 1.dp,
                            color = Color.Gray.copy(alpha = 0.3f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onKeepNewOnly)
                        .testTag("prefix_dialog_new_only")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("الجهات الجديدة غير المحفوظة فقط", "New unsaved contacts only"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = tr(
                                    "الإبقاء على أسماء الأرقام المحفوظة مسبقاً كما هي، وبدء الترقيم من جديد ($newPrefix 1).",
                                    "Leave existing saved contact names untouched and restart numbering from ($newPrefix 1)."
                                ),
                                fontSize = 11.sp,
                                color = Color.Gray
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.End)
                        .heightIn(min = 48.dp)
                        .testTag("prefix_dialog_dismiss_button")
                ) {
                    Text(tr("إغلاق دون تغيير السياسة", "Keep current policy"))
                }
            }
        }
    }
}
