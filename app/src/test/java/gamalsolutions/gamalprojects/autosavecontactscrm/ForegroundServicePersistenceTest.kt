package gamalsolutions.gamalprojects.autosavecontactscrm

import android.app.AlarmManager
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import gamalsolutions.gamalprojects.autosavecontactscrm.notifications.NotificationHelper
import gamalsolutions.gamalprojects.autosavecontactscrm.receivers.ServiceRestartReceiver
import gamalsolutions.gamalprojects.autosavecontactscrm.services.AutoSaveForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ForegroundServicePersistenceTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        AutoSaveForegroundService.setMonitoringEnabled(context, false)
    }

    @Test
    fun `foreground notification is ongoing and uses custom app icons`() {
        NotificationHelper.createNotificationChannels(context)
        val notification = NotificationHelper.getForegroundServiceNotification(
            context,
            savedCount = 12,
            statusText = "رصد مستمر نشط بالخلفية"
        )
        assertTrue((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((notification.flags and Notification.FLAG_NO_CLEAR) != 0)
        assertEquals(R.drawable.ic_stat_autosave, notification.smallIcon.resId)
        assertNotNull(notification.getLargeIcon())
        val launcherDrawable = androidx.core.content.ContextCompat.getDrawable(context, R.mipmap.ic_launcher)
        assertNotNull(launcherDrawable)
        assertTrue(launcherDrawable is android.graphics.drawable.AdaptiveIconDrawable)
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.mipmap.ic_launcher_round))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_background))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_monochrome))
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_stat_autosave))
        assertNotNull(android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.ic_stat_autosave))

        NotificationHelper.showNotification(context, "عميل جديد", "+967774440982")
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val posted = Shadows.shadowOf(nm).allNotifications.lastOrNull()
        assertNotNull(posted)
        assertEquals(R.drawable.ic_stat_autosave, posted!!.smallIcon.resId)
        assertNotNull(posted.getLargeIcon())
    }

    @Test
    fun `service remains enabled onTaskRemoved schedules restart alarm and only stops on explicit stop`() {
        val controller = Robolectric.buildService(AutoSaveForegroundService::class.java)
        val service = controller.create().get()

        val startResult = service.onStartCommand(Intent(context, AutoSaveForegroundService::class.java), 0, 1)
        assertEquals(Service.START_STICKY, startResult)
        assertTrue(AutoSaveForegroundService.isRunning)
        assertTrue(AutoSaveForegroundService.isMonitoringEnabled(context))

        val shadowService = Shadows.shadowOf(service)
        assertNotNull(shadowService.lastForegroundNotification)
        assertEquals(NotificationHelper.NOTIFICATION_ID_FOREGROUND, shadowService.lastForegroundNotificationId)

        // Swiping app from recents triggers onTaskRemoved -> schedules restart alarm & keeps monitoring enabled
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        assertTrue(AutoSaveForegroundService.isMonitoringEnabled(context))

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val shadowAlarmManager = Shadows.shadowOf(alarmManager)
        assertNotNull(shadowAlarmManager.nextScheduledAlarm)

        // Simulating ServiceRestartReceiver firing while service is down restores service
        val shadowApp = Shadows.shadowOf(context as android.app.Application)
        shadowApp.clearStartedServices()

        service.onDestroy()
        assertFalse(AutoSaveForegroundService.isRunning)
        assertTrue(AutoSaveForegroundService.isMonitoringEnabled(context))

        val restartReceiver = ServiceRestartReceiver()
        restartReceiver.onReceive(
            context,
            Intent(AutoSaveForegroundService.ACTION_RESTART_MONITORING)
        )
        val restartedIntent = shadowApp.nextStartedService
        assertNotNull(restartedIntent)
        assertEquals(AutoSaveForegroundService::class.java.name, restartedIntent!!.component?.className)

        // Explicit user stop clears monitoring flag and returns START_NOT_STICKY
        val stopController = Robolectric.buildService(AutoSaveForegroundService::class.java).create()
        val stopResult = stopController.get().onStartCommand(
            Intent(context, AutoSaveForegroundService::class.java).apply {
                action = AutoSaveForegroundService.ACTION_STOP_SERVICE
            },
            0,
            2
        )
        assertEquals(Service.START_NOT_STICKY, stopResult)
        assertFalse(AutoSaveForegroundService.isMonitoringEnabled(context))
        assertFalse(AutoSaveForegroundService.isRunning)

        shadowApp.clearStartedServices()
        restartReceiver.onReceive(
            context,
            Intent(AutoSaveForegroundService.ACTION_RESTART_MONITORING)
        )
        assertNull(shadowApp.nextStartedService)
    }
}
