package com.justreps.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.justreps.JustRepsApplication
import com.justreps.MainActivity
import com.justreps.R
import com.justreps.core.session.SessionState
import com.justreps.core.session.SetPhase
import kotlinx.coroutines.launch

/**
 * Foreground service (type `health`) that keeps the workout alive with the screen off:
 * - holds a partial wake lock while counting so sensor callbacks keep arriving;
 * - shows an Ongoing Activity so the watch face / recents lead back to the app;
 * - restarts (START_STICKY) and resumes the persisted session if the process was killed.
 */
class WorkoutService : LifecycleService() {

    companion object {
        private const val CHANNEL_ID = "workout"
        private const val NOTIFICATION_ID = 1
        private const val WAKELOCK_TIMEOUT_MS = 4L * 60 * 60 * 1000

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, WorkoutService::class.java))
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var ongoing: OngoingActivity? = null
    private var lastStatusKey: String? = null
    private var observing = false

    private val manager get() = (application as JustRepsApplication).sessionManager

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        goForeground(manager.state.value)
        if (!observing) {
            observing = true
            lifecycleScope.launch {
                if (manager.state.value == null && !manager.restore()) {
                    stopNow()
                    return@launch
                }
                manager.state.collect { s ->
                    if (s == null || s.isEnded) {
                        stopNow()
                    } else {
                        updateWakeLock(s)
                        updateStatus(s)
                    }
                }
            }
        }
        return START_STICKY
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun statusText(s: SessionState?): String = when (s?.phase) {
        null -> getString(R.string.notification_title)
        SetPhase.ACTIVE, SetPhase.END_CANDIDATE -> getString(R.string.set_n, s.setNumber)
        SetPhase.REST -> getString(R.string.rest)
        SetPhase.REST_COMPLETE -> getString(R.string.ready)
        SetPhase.PAUSED -> getString(R.string.paused)
        SetPhase.READY -> getString(R.string.start_moving)
    }

    private fun notificationBuilder(text: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_rep)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(text)
        .setCategory(NotificationCompat.CATEGORY_WORKOUT)
        .setOngoing(true)
        .setSilent(true)
        .setContentIntent(contentIntent())
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun goForeground(s: SessionState?) {
        val text = statusText(s)
        val builder = notificationBuilder(text)
        val activity = OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_stat_rep)
            .setTouchIntent(contentIntent())
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setStatus(Status.Builder().addTemplate(text).build())
            .build()
        activity.apply(applicationContext)
        ongoing = activity
        // ServiceCompat ignores the type below API 29; the constant is inlined, so this is safe on API 30–33.
        @Suppress("InlinedApi")
        ServiceCompat.startForeground(this, NOTIFICATION_ID, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
    }

    /** Only touch the notification when what it says changes (not on every rep). */
    private fun updateStatus(s: SessionState) {
        val key = "${s.phase}-${s.setNumber}"
        if (key == lastStatusKey) return
        lastStatusKey = key
        val text = statusText(s)
        // Without notification permission (Android 13+ denied) the service still runs; only the
        // status text cannot be refreshed.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ongoing?.update(applicationContext, Status.Builder().addTemplate(text).build())
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notificationBuilder(text).build())
    }

    /** No sensors run while paused, so the CPU may sleep. */
    private fun updateWakeLock(s: SessionState) {
        if (s.phase == SetPhase.PAUSED) {
            wakeLock?.takeIf { it.isHeld }?.release()
            return
        }
        val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JustReps:workout").also { wakeLock = it }
        if (!wl.isHeld) wl.acquire(WAKELOCK_TIMEOUT_MS)
    }

    private fun stopNow() {
        wakeLock?.takeIf { it.isHeld }?.release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}
