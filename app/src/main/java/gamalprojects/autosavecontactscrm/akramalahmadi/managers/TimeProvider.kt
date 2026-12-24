package gamalsolutions.gamalprojects.autosavecontactscrm.managers

import android.content.Context
import android.os.SystemClock

interface TimeProvider {
    fun wallClock(): Long
    fun elapsedRealtime(): Long
}

object SystemTimeProvider : TimeProvider {
    override fun wallClock(): Long = System.currentTimeMillis()
    override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
}

data class TimeSanityEvaluation(
    val wallClockMillis: Long,
    val elapsedRealtimeMillis: Long,
    val isClockTampered: Boolean,
    val expectedMinWallClockMillis: Long
)

class ClockTamperingGuard(
    private val timeProvider: TimeProvider = SystemTimeProvider
) {
    companion object {
        private const val PREFS_NAME = "clock_guard_prefs"
        private const val KEY_HIGH_WATER_WALL = "high_water_wall_ms"
        private const val KEY_ANCHOR_WALL = "anchor_wall_ms"
        private const val KEY_ANCHOR_ELAPSED = "anchor_elapsed_ms"
    }

    fun evaluate(context: Context, profileLastSeenAt: Long?): TimeSanityEvaluation {
        val nowWall = timeProvider.wallClock()
        val nowElapsed = timeProvider.elapsedRealtime()

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedHighWater = prefs.getLong(KEY_HIGH_WATER_WALL, 0L)
        val anchorWall = prefs.getLong(KEY_ANCHOR_WALL, 0L)
        val anchorElapsed = prefs.getLong(KEY_ANCHOR_ELAPSED, 0L)

        // Within same boot session, elapsedRealtime guarantees monotonic minimum wall clock
        val monotonicEstimate = if (anchorWall > 0L && nowElapsed >= anchorElapsed) {
            anchorWall + (nowElapsed - anchorElapsed)
        } else {
            0L
        }

        val referenceTime = maxOf(
            profileLastSeenAt ?: 0L,
            storedHighWater,
            monotonicEstimate
        )
        val tolerance = SubscriptionConstants.CLOCK_TAMPER_TOLERANCE_MS
        val tampered = referenceTime > 0L && nowWall < (referenceTime - tolerance)

        if (!tampered) {
            val nextHighWater = maxOf(storedHighWater, nowWall)
            val editor = prefs.edit().putLong(KEY_HIGH_WATER_WALL, nextHighWater)
            if (anchorWall <= 0L || nowElapsed < anchorElapsed) {
                editor.putLong(KEY_ANCHOR_WALL, nowWall)
                    .putLong(KEY_ANCHOR_ELAPSED, nowElapsed)
            }
            editor.apply()
        }

        return TimeSanityEvaluation(
            wallClockMillis = nowWall,
            elapsedRealtimeMillis = nowElapsed,
            isClockTampered = tampered,
            expectedMinWallClockMillis = referenceTime
        )
    }

    fun nowWallClock(): Long = timeProvider.wallClock()
    fun elapsedRealtime(): Long = timeProvider.elapsedRealtime()
}
