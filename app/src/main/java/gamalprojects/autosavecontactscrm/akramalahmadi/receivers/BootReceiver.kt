package gamalsolutions.gamalprojects.autosavecontactscrm.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import gamalsolutions.gamalprojects.autosavecontactscrm.services.AutoSaveForegroundService
import gamalsolutions.gamalprojects.autosavecontactscrm.services.SubscriptionRefreshJobService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            SubscriptionRefreshJobService.schedule(context)
            if (AutoSaveForegroundService.isMonitoringEnabled(context)) {
                Log.i("BootReceiver", "System event $action. Re-triggering CRM monitoring foreground service.")
                AutoSaveForegroundService.startIfEnabled(context)
            }
        }
    }
}
