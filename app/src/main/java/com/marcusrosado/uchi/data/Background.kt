package com.marcusrosado.uchi.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.marcusrosado.uchi.BuildConfig
import com.marcusrosado.uchi.MainActivity
import com.marcusrosado.uchi.R
import com.marcusrosado.uchi.UchiApp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/** The notifications, and whether the daily look runs. */
class Alerts(private val context: Context) {
    private val memory = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(UPDATES, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(INSTALLS, context.getString(R.string.channel_installs), NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    val permitted get() = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    val on get() = permitted && memory.getBoolean("daily", false)

    fun turn(on: Boolean) {
        memory.edit { putBoolean("daily", on) }
        val work = WorkManager.getInstance(context)
        if (!on) {
            work.cancelUniqueWork("look")
            return
        }
        val daily = PeriodicWorkRequestBuilder<DailyLook>(1, TimeUnit.DAYS)
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setInitialDelay(12, TimeUnit.HOURS)
            .build()
        work.enqueueUniquePeriodicWork("look", ExistingPeriodicWorkPolicy.UPDATE, daily)
    }

    /** Says it once per version. */
    fun tell(updates: List<Entry>) {
        val now = updates.map { "${it.pkg}:${it.offer?.facts?.code}:${it.offer?.facts?.version}" }.toSet()
        val told = memory.getStringSet("told", emptySet()).orEmpty()
        memory.edit { putStringSet("told", now) }
        if (!on || (now - told).isEmpty()) return
        val names = updates.joinToString { it.name }
        manager.notify(
            1,
            NotificationCompat.Builder(context, UPDATES)
                .setSmallIcon(R.drawable.ic_mark)
                .setContentTitle(context.resources.getQuantityString(R.plurals.updates, updates.size, updates.size))
                .setContentText(names)
                .setStyle(NotificationCompat.BigTextStyle().bigText(names))
                .setContentIntent(opens())
                .setAutoCancel(true)
                .build(),
        )
    }

    fun updated() = manager.notify(
        3,
        NotificationCompat.Builder(context, UPDATES)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(context.getString(R.string.notify_self, BuildConfig.VERSION_NAME))
            .setContentIntent(opens())
            .setAutoCancel(true)
            .build(),
    )

    fun seen() {
        manager.cancel(1)
        manager.cancel(3)
    }

    fun progress(steps: Collection<Step>): Notification {
        val busy = steps.filter { it.busy }
        val waiting = busy.firstOrNull { it is Step.Confirm }
        val parts = busy.filterIsInstance<Step.Loading>()
        return NotificationCompat.Builder(context, INSTALLS)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(
                if (waiting != null) context.getString(R.string.notify_confirm, waiting.name) else busy.joinToString { it.name }.ifEmpty { context.getString(R.string.app_name) },
            )
            .setProgress(100, (parts.map { it.part }.average().takeIf { !it.isNaN() } ?: 0.0).times(100).toInt(), parts.isEmpty())
            .setContentIntent(opens())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun opens() = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val UPDATES = "updates"
        const val INSTALLS = "installs"
    }
}

/** Looks once a day while Uchi is closed. */
class DailyLook(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as UchiApp
        app.hub.look()
        app.alerts.tell(app.hub.updates())
        return Result.success()
    }
}

/** Keeps the phone from putting Uchi to sleep while something downloads or installs. */
class InstallService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as UchiApp
        startForeground(2, app.alerts.progress(app.installs.steps.value.values), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (awake == null) {
            awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "uchi:install").apply { acquire(60 * 60 * 1000L) }
            val manager = getSystemService(NotificationManager::class.java)
            scope.launch {
                app.installs.steps.sample(300).collect { steps ->
                    if (steps.values.any { it.busy }) manager.notify(2, app.alerts.progress(steps.values)) else stopSelf()
                }
            }
            // sample() only speaks after a change, and everything may be over already.
            scope.launch {
                kotlinx.coroutines.delay(500)
                if (app.installs.steps.value.values.none { it.busy }) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Android gives this kind of service six hours a day. A question nobody answered can take that long. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        awake?.takeIf { it.isHeld }?.release()
    }
}
