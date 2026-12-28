package gamalprojects.autosavecontactscrm.akramalahmadi.managers

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import gamalprojects.autosavecontactscrm.akramalahmadi.services.NotificationListenerServiceImpl

object PermissionManager {

    // Safe, minimal runtime permissions
    val RUNTIME_PERMISSIONS = buildList {
        add(android.Manifest.permission.READ_CONTACTS)
        add(android.Manifest.permission.WRITE_CONTACTS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * Checks if all required runtime permissions are granted.
     */
    fun hasAllRuntimePermissions(context: Context): Boolean {
        return RUNTIME_PERMISSIONS.all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    /**
     * Checks if notification listener service is approved.
     */
    fun isNotificationListenerEnabled(context: Context): Boolean {
        return try {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            if (flat != null) {
                val names = flat.split(":")
                for (name in names) {
                    val cn = ComponentName.unflattenFromString(name)
                    if (cn != null &&
                        cn.packageName == context.packageName &&
                        cn.className == NotificationListenerServiceImpl::class.java.name
                    ) {
                        return true
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Prompts the user to enable Notification Listener settings.
     */
    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    /**
     * Requests Android to rebind the NotificationListenerService if access is already granted
     * (useful after APK updates or when an OEM kills the listener process).
     */
    fun ensureNotificationListenerBound(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        if (!isNotificationListenerEnabled(context)) return false
        return try {
            val component = ComponentName(
                context.applicationContext,
                NotificationListenerServiceImpl::class.java
            )
            android.service.notification.NotificationListenerService.requestRebind(component)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Checks whether the app holds the safe Call Screening role (Android 10+).
     */
    fun isCallScreeningRoleHeld(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val roleManager = context.getSystemService(RoleManager::class.java) ?: return false
                roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
                    roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    /**
     * Creates the system role request intent for Call Screening (Android 10+), or null if unavailable.
     */
    fun createCallScreeningRoleIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return try {
                val roleManager = context.getSystemService(RoleManager::class.java) ?: return null
                if (roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                    roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    /**
     * Opens Default Apps settings as a fallback for Call Screening selection.
     */
    fun openDefaultAppsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    /**
     * Checks whether AutoSaveAccessibilityService is enabled in Android Accessibility Settings.
     */
    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        return try {
            val expectedComponent = ComponentName(
                context.applicationContext,
                gamalprojects.autosavecontactscrm.akramalahmadi.services.AutoSaveAccessibilityService::class.java
            ).flattenToString()
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            enabledServices.split(':').any { entry ->
                val cn = ComponentName.unflattenFromString(entry)
                cn != null && cn.flattenToString().equals(expectedComponent, ignoreCase = true)
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Opens Android Accessibility Settings so the user can manually enable scroll capture.
     */
    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
