package gamalprojects.autosavecontactscrm.akramalahmadi

import android.app.Application
import gamalprojects.autosavecontactscrm.akramalahmadi.notifications.NotificationHelper
import gamalprojects.autosavecontactscrm.akramalahmadi.services.SubscriptionRefreshJobService

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createNotificationChannels(this)
        SubscriptionRefreshJobService.schedule(this)
        gamalprojects.autosavecontactscrm.akramalahmadi.managers.PermissionManager.ensureNotificationListenerBound(this)
    }
}
