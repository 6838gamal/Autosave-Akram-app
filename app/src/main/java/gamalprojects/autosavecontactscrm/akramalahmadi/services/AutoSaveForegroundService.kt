package gamalprojects.autosavecontactscrm.akramalahmadi.services

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.Keep
import gamalprojects.autosavecontactscrm.akramalahmadi.database.AppDatabase
import gamalprojects.autosavecontactscrm.akramalahmadi.notifications.NotificationHelper
import gamalprojects.autosavecontactscrm.akramalahmadi.repositories.ContactsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@Keep
class AutoSaveForegroundService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var repository: ContactsRepository
    @Volatile
    private var latestSavedCount: Int = 0
    @Volatile
    private var isExplicitStop: Boolean = false

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "Service onCreate")
        isRunning = true
        isExplicitStop = false

        try {
            NotificationHelper.createNotificationChannels(this)
            ensureForegroundNotification(latestSavedCount, "رصد مستمر نشط بالخلفية")

            val db = AppDatabase.getDatabase(this)
            repository = ContactsRepository(db)

            serviceScope.launch {
                try {
                    repository.contactsCount.collect { count ->
                        latestSavedCount = count
                        try {
                            val updatedNotification = NotificationHelper.getForegroundServiceNotification(
                                this@AutoSaveForegroundService,
                                count,
                                "رصد مستمر نشط بالخلفية"
                            )
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                            nm?.notify(NotificationHelper.NOTIFICATION_ID_FOREGROUND, updatedNotification)
                        } catch (t: Throwable) {
                            Log.e(TAG, "Failed to update foreground notification: ${t.message}", t)
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Error collecting contacts count: ${t.message}", t)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error initializing foreground service: ${t.message}", t)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "Service onStartCommand action=${intent?.action}")

        if (intent?.action == ACTION_STOP_SERVICE) {
            isExplicitStop = true
            isRunning = false
            setMonitoringEnabled(this, false)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error stopping foreground: ${t.message}", t)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        isExplicitStop = false
        isRunning = true
        setMonitoringEnabled(this, true)
        ensureForegroundNotification(latestSavedCount, "رصد مستمر نشط بالخلفية")
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(TAG, "App task removed from recents; relying on START_STICKY without forced restarts.")
        if (isMonitoringEnabled(applicationContext)) {
            ensureForegroundNotification(latestSavedCount, "رصد مستمر نشط بالخلفية")
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isRunning = false
        try {
            serviceScope.cancel()
        } catch (t: Throwable) {
            Log.e(TAG, "Error cancelling service scope: ${t.message}", t)
        }
        Log.d(TAG, "Service onDestroy explicitStop=$isExplicitStop")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun ensureForegroundNotification(count: Int, statusText: String) {
        try {
            val notification = NotificationHelper.getForegroundServiceNotification(
                this,
                count,
                statusText
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NotificationHelper.NOTIFICATION_ID_FOREGROUND,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(
                    NotificationHelper.NOTIFICATION_ID_FOREGROUND,
                    notification
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to post foreground notification: ${t.message}", t)
        }
    }

    companion object {
        private const val TAG = "AutoSaveForegroundService"
        const val ACTION_STOP_SERVICE = "gamalprojects.autosavecontactscrm.akramalahmadi.services.ACTION_STOP_SERVICE"
        private const val PREFS_NAME = "service_monitoring_prefs"
        private const val KEY_MONITORING_ENABLED = "monitoring_enabled"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun isMonitoringEnabled(context: Context): Boolean {
            return context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_MONITORING_ENABLED, false)
        }

        fun setMonitoringEnabled(context: Context, enabled: Boolean) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MONITORING_ENABLED, enabled)
                .apply()
        }

        fun start(context: Context) {
            val appContext = context.applicationContext
            setMonitoringEnabled(appContext, true)
            startServiceInternal(appContext)
        }

        fun startIfEnabled(context: Context) {
            val appContext = context.applicationContext
            if (isMonitoringEnabled(appContext) && !isRunning) {
                startServiceInternal(appContext)
            }
        }

        private fun startServiceInternal(appContext: Context) {
            try {
                NotificationHelper.createNotificationChannels(appContext)
                val intent = Intent(appContext, AutoSaveForegroundService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Cannot start foreground service due to OS restrictions: ${e.message}", e)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            setMonitoringEnabled(appContext, false)
            try {
                val intent = Intent(appContext, AutoSaveForegroundService::class.java).apply {
                    action = ACTION_STOP_SERVICE
                }
                appContext.startService(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Cannot stop foreground service: ${e.message}", e)
            }
        }
    }
}
