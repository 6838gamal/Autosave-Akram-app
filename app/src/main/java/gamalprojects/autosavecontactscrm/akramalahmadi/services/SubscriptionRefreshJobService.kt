package gamalsolutions.gamalprojects.autosavecontactscrm.services

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import gamalsolutions.gamalprojects.autosavecontactscrm.database.AppDatabase
import gamalsolutions.gamalprojects.autosavecontactscrm.managers.AppPreferences
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.DbConnectionStatus
import gamalsolutions.gamalprojects.autosavecontactscrm.repositories.SubscriptionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Silent hourly background job that refreshes full subscription plan data
 * (plan label, duration, tier, activation/expiry dates, remaining time, quota, and status)
 * whenever internet connectivity is available, without disturbing the user.
 */
class SubscriptionRefreshJobService : JobService() {

    private var scope: CoroutineScope? = null
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val appContext = applicationContext
        if (!hasInternetConnection(appContext)) {
            return false
        }

        val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = jobScope
        activeJob = jobScope.launch {
            var needsReschedule = false
            try {
                val repo = SubscriptionRepository(AppDatabase.getDatabase(appContext))
                if (repo.isDatabaseConfigured()) {
                    val outcome = repo.verifyCurrentSession(context = appContext)
                    val pendingUpdate = repo.hasPendingTelemetrySync()
                    if (outcome.dbStatus !is DbConnectionStatus.Connected || outcome.isConnectionError || pendingUpdate) {
                        needsReschedule = true
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Silent hourly subscription refresh skipped: ${t.message}")
                needsReschedule = true
            } finally {
                jobFinished(params, needsReschedule)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        activeJob?.cancel()
        scope?.cancel()
        activeJob = null
        scope = null
        return true
    }

    override fun onDestroy() {
        activeJob?.cancel()
        scope?.cancel()
        activeJob = null
        scope = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SubRefreshJob"
        const val JOB_ID = 9401
        const val REFRESH_INTERVAL_MS = AppPreferences.SUBSCRIPTION_REFRESH_INTERVAL_MS

        fun hasInternetConnection(context: Context): Boolean {
            return try {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val activeNetwork = cm.activeNetwork ?: return false
                val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } catch (_: Throwable) {
                false
            }
        }

        fun schedule(context: Context) {
            try {
                val appContext = context.applicationContext
                val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return
                val existing = scheduler.getPendingJob(JOB_ID)
                if (existing != null &&
                    existing.intervalMillis == REFRESH_INTERVAL_MS &&
                    existing.networkType == JobInfo.NETWORK_TYPE_ANY &&
                    existing.isPersisted
                ) {
                    return
                }
                val component = ComponentName(appContext, SubscriptionRefreshJobService::class.java)
                val jobInfo = JobInfo.Builder(JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(REFRESH_INTERVAL_MS)
                    .setPersisted(true)
                    .build()
                scheduler.schedule(jobInfo)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to schedule hourly subscription refresh job: ${t.message}")
            }
        }
    }
}
