package gamalsolutions.gamalprojects.autosavecontactscrm.presentation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

object DeveloperContactInfo {
    const val COMPANY_AR = "جمال للحلول التقنية"
    const val COMPANY_EN = "Gamal Tech Solutions"
    const val NAME_AR = "م. جمال المقاطري"
    const val NAME_EN = "Eng. Gamal Al-Maqtari"
    const val ROLE_AR = "مطور تطبيقات Native Android"
    const val ROLE_EN = "Native Android Developer"
    const val EMAIL = "applicationsdeveloper6838@gmail.com"
    const val PHONE_DISPLAY = "+967774440982"
    const val PHONE_DIGITS = "967774440982"
    const val WHATSAPP_USERNAME = "@GamalAlhwish"
    const val WHATSAPP_HANDLE = "GamalAlhwish"
    const val WHATSAPP_URL = "https://wa.me/$WHATSAPP_HANDLE"

    fun formatShareText(language: AppLanguage): String {
        return if (language == AppLanguage.ARABIC) {
            buildString {
                appendLine("$COMPANY_AR ($COMPANY_EN)")
                appendLine("$NAME_AR — $ROLE_AR")
                appendLine("تطبيق AutoSave Contacts CRM")
                appendLine("رقم التواصل: $PHONE_DISPLAY")
                appendLine("البريد الإلكتروني: $EMAIL")
                appendLine("مستخدم الواتساب: $WHATSAPP_USERNAME")
                append("رابط واتساب المباشر: $WHATSAPP_URL")
            }
        } else {
            buildString {
                appendLine("$COMPANY_EN ($COMPANY_AR)")
                appendLine("$NAME_EN — $ROLE_EN")
                appendLine("AutoSave Contacts CRM")
                appendLine("Contact Phone: $PHONE_DISPLAY")
                appendLine("Email: $EMAIL")
                appendLine("WhatsApp: $WHATSAPP_USERNAME")
                append("WhatsApp Link: $WHATSAPP_URL")
            }
        }
    }

    fun copyValue(
        context: Context,
        label: String,
        value: String,
        language: AppLanguage
    ) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(
            context,
            trText(language, "تم نسخ $label: $value", "Copied $label: $value"),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun openEmailClient(
        context: Context,
        language: AppLanguage,
        subject: String = "AutoSave Contacts CRM"
    ) {
        val sendToIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:$EMAIL")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(sendToIntent)
        } catch (_: Exception) {
            val fallbackIntent = Intent(Intent.ACTION_SEND).apply {
                type = "message/rfc822"
                putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(
                    Intent.createChooser(
                        fallbackIntent,
                        trText(language, "اختيار تطبيق البريد الإلكتروني", "Choose Email App")
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                )
            } catch (_: Exception) {
                copyValue(
                    context = context,
                    label = trText(language, "البريد الإلكتروني", "Email"),
                    value = EMAIL,
                    language = language
                )
            }
        }
    }

    fun openWhatsAppHandle(context: Context, language: AppLanguage) {
        val uri = Uri.parse(WHATSAPP_URL)
        val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(viewIntent)
        } catch (_: Exception) {
            copyValue(
                context = context,
                label = trText(language, "مستخدم الواتساب", "WhatsApp Username"),
                value = WHATSAPP_USERNAME,
                language = language
            )
            // Attempt opening installed WhatsApp / WhatsApp Business directly so user can paste handle
            val pm = context.packageManager
            val launchIntent = pm.getLaunchIntentForPackage("com.whatsapp")
                ?: pm.getLaunchIntentForPackage("com.whatsapp.w4b")
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(launchIntent)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun shareContactCard(context: Context, language: AppLanguage) {
        val text = formatShareText(language)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, trText(language, "بيانات التواصل مع المطور", "Developer Contact Info"))
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(
                Intent.createChooser(
                    shareIntent,
                    trText(language, "تحويل ومشاركة بيانات المطور", "Share Developer Contact")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            )
        } catch (_: Exception) {
            copyValue(
                context = context,
                label = trText(language, "بيانات المطور", "Developer Info"),
                value = text,
                language = language
            )
        }
    }

    fun dialPhone(context: Context, language: AppLanguage) {
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$PHONE_DISPLAY")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(dialIntent)
        } catch (_: Exception) {
            copyValue(
                context = context,
                label = trText(language, "رقم التواصل", "Contact Phone"),
                value = PHONE_DISPLAY,
                language = language
            )
        }
    }

    fun saveToPhoneContacts(context: Context, language: AppLanguage) {
        val displayName = trText(language, NAME_AR, NAME_EN)
        val company = trText(language, "$COMPANY_AR — $COMPANY_EN", COMPANY_EN)
        val role = trText(language, ROLE_AR, ROLE_EN)
        val insertIntent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.NAME, displayName)
            putExtra(ContactsContract.Intents.Insert.COMPANY, company)
            putExtra(ContactsContract.Intents.Insert.JOB_TITLE, role)
            putExtra(ContactsContract.Intents.Insert.PHONE, PHONE_DISPLAY)
            putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
            putExtra(ContactsContract.Intents.Insert.EMAIL, EMAIL)
            putExtra(ContactsContract.Intents.Insert.EMAIL_TYPE, ContactsContract.CommonDataKinds.Email.TYPE_WORK)
            putExtra(
                ContactsContract.Intents.Insert.NOTES,
                "$COMPANY_EN | Phone: $PHONE_DISPLAY | WhatsApp: $WHATSAPP_USERNAME ($WHATSAPP_URL)"
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(insertIntent)
        } catch (_: Exception) {
            copyValue(
                context = context,
                label = trText(language, "بيانات المطور", "Developer Info"),
                value = formatShareText(language),
                language = language
            )
        }
    }
}

@Composable
fun DeveloperContactCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val haptic = LocalHapticFeedback.current

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val whatsappGreen = Color(0xFF10B981)

    var emailCopied by remember { mutableStateOf(false) }
    var phoneCopied by remember { mutableStateOf(false) }
    var whatsappCopied by remember { mutableStateOf(false) }

    LaunchedEffect(emailCopied) {
        if (emailCopied) {
            delay(1800)
            emailCopied = false
        }
    }

    LaunchedEffect(phoneCopied) {
        if (phoneCopied) {
            delay(1800)
            phoneCopied = false
        }
    }

    LaunchedEffect(whatsappCopied) {
        if (whatsappCopied) {
            delay(1800)
            whatsappCopied = false
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.35f),
                        secondary.copy(alpha = 0.30f)
                    )
                ),
                shape = RoundedCornerShape(22.dp)
            )
            .testTag("developer_contact_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top Gradient Developer Identity Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.13f),
                                secondary.copy(alpha = 0.08f)
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(primary, secondary)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Code,
                            contentDescription = tr("أيقونة المطور", "Developer Icon"),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = tr(DeveloperContactInfo.NAME_AR, DeveloperContactInfo.NAME_EN),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(3.dp))

                        Text(
                            text = tr(
                                "${DeveloperContactInfo.COMPANY_AR} | ${DeveloperContactInfo.COMPANY_EN}",
                                "${DeveloperContactInfo.COMPANY_EN} • ${DeveloperContactInfo.ROLE_EN}"
                            ),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tr("مطور النظام • ${DeveloperContactInfo.ROLE_AR}", "System Developer"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Quick Copy-All icon in header
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            DeveloperContactInfo.copyValue(
                                context = context,
                                label = trText(appLanguage, "بيانات المطور", "Developer Info"),
                                value = DeveloperContactInfo.formatShareText(appLanguage),
                                language = appLanguage
                            )
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("copy_all_developer_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPasteGo,
                            contentDescription = tr("نسخ كل بيانات المطور", "Copy all developer info"),
                            tint = primary
                        )
                    }
                }
            }

            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = tr(
                        "يتيح تطبيق AutoSave CRM للمؤسسات والشركات بناء أكبر وأدق قاعدة عملاء دافئة ومستهدفة تلقائياً من المكالمات والرسائل والواتساب.",
                        "AutoSave CRM empowers teams and businesses to automatically build an organized lead database from phone calls, SMS, and WhatsApp."
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Contact Phone Visible & Selectable Channel Row
                DeveloperChannelItemCard(
                    title = tr("رقم التواصل والدعم", "Contact & Support Phone"),
                    value = DeveloperContactInfo.PHONE_DISPLAY,
                    icon = Icons.Default.Call,
                    accentColor = primary,
                    isCopied = phoneCopied,
                    cardTag = "developer_phone_card",
                    valueTag = "developer_phone_text",
                    copyButtonTag = "copy_developer_phone_button",
                    openButtonTag = "dial_developer_phone_button",
                    copyDescription = tr("نسخ رقم التواصل", "Copy contact phone"),
                    openDescription = tr("الاتصال بالرقم", "Call phone number"),
                    onOpen = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        DeveloperContactInfo.dialPhone(context, appLanguage)
                    },
                    onCopy = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DeveloperContactInfo.copyValue(
                            context = context,
                            label = trText(appLanguage, "رقم التواصل", "Contact Phone"),
                            value = DeveloperContactInfo.PHONE_DISPLAY,
                            language = appLanguage
                        )
                        phoneCopied = true
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Email Visible & Selectable Channel Row
                DeveloperChannelItemCard(
                    title = tr("البريد الإلكتروني المباشر", "Direct Email"),
                    value = DeveloperContactInfo.EMAIL,
                    icon = Icons.Default.Email,
                    accentColor = secondary,
                    isCopied = emailCopied,
                    cardTag = "developer_email_card",
                    valueTag = "developer_email_text",
                    copyButtonTag = "copy_developer_email_button",
                    openButtonTag = "open_developer_email_button",
                    copyDescription = tr("نسخ البريد الإلكتروني", "Copy email address"),
                    openDescription = tr("إرسال بريد إلكتروني", "Send email"),
                    onOpen = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        DeveloperContactInfo.openEmailClient(context, appLanguage)
                    },
                    onCopy = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DeveloperContactInfo.copyValue(
                            context = context,
                            label = trText(appLanguage, "البريد الإلكتروني", "Email"),
                            value = DeveloperContactInfo.EMAIL,
                            language = appLanguage
                        )
                        emailCopied = true
                    }
                )

                Spacer(modifier = Modifier.height(10.dp))

                // WhatsApp Username Visible & Selectable Channel Row
                DeveloperChannelItemCard(
                    title = tr("حساب الواتساب", "WhatsApp Username"),
                    value = DeveloperContactInfo.WHATSAPP_USERNAME,
                    icon = Icons.AutoMirrored.Filled.Chat,
                    accentColor = whatsappGreen,
                    isCopied = whatsappCopied,
                    cardTag = "developer_whatsapp_card",
                    valueTag = "developer_whatsapp_text",
                    copyButtonTag = "copy_developer_whatsapp_button",
                    openButtonTag = "open_developer_whatsapp_button",
                    copyDescription = tr("نسخ مستخدم الواتساب", "Copy WhatsApp username"),
                    openDescription = tr("فتح محادثة واتساب", "Open WhatsApp chat"),
                    onOpen = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        DeveloperContactInfo.openWhatsAppHandle(context, appLanguage)
                    },
                    onCopy = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DeveloperContactInfo.copyValue(
                            context = context,
                            label = trText(appLanguage, "مستخدم الواتساب", "WhatsApp Username"),
                            value = DeveloperContactInfo.WHATSAPP_USERNAME,
                            language = appLanguage
                        )
                        whatsappCopied = true
                    }
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Primary Direct Contact Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            DeveloperContactInfo.openEmailClient(context, appLanguage)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = secondary,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("contact_dev_email_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("إرسال بريد", "Send Email"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = {
                            DeveloperContactInfo.openWhatsAppHandle(context, appLanguage)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = whatsappGreen,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("contact_dev_whatsapp_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("واتساب المطور", "WhatsApp"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Portable & Transferable Actions ("نقل وتحويل" - Share/Forward & Save to Contacts)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            DeveloperContactInfo.shareContactCard(context, appLanguage)
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("share_developer_contact_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("تحويل ومشاركة", "Share Card"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            DeveloperContactInfo.saveToPhoneContacts(context, appLanguage)
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("save_developer_contact_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = secondary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = tr("حفظ بالهاتف", "Save Contact"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeveloperChannelItemCard(
    title: String,
    value: String,
    icon: ImageVector,
    accentColor: Color,
    isCopied: Boolean,
    cardTag: String,
    valueTag: String,
    copyButtonTag: String,
    openButtonTag: String,
    copyDescription: String,
    openDescription: String,
    onOpen: () -> Unit,
    onCopy: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = accentColor.copy(alpha = 0.25f),
                shape = RoundedCornerShape(14.dp)
            )
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .testTag(cardTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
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
                    text = title,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(2.dp))
                SelectionContainer {
                    Text(
                        text = value,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(valueTag)
                    )
                }
            }

            IconButton(
                onClick = onCopy,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(copyButtonTag)
            ) {
                AnimatedContent(
                    targetState = isCopied,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(180))
                    },
                    label = "copy_icon_anim"
                ) { copied ->
                    Icon(
                        imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = copyDescription,
                        tint = if (copied) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            IconButton(
                onClick = onOpen,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(openButtonTag)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = openDescription,
                    tint = accentColor,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}
