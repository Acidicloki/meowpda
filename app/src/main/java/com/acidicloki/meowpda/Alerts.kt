package com.acidicloki.meowpda

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** The two bars we alert on, with what tapping the alert should open. */
enum class Watched(val key: String, val label: String, val path: String, val nudge: String, val id: Int) {
    ENERGY("energy", "Energy", "/cat-tree", "time to hit the Cat Tree", 1),
    NERVE("nerve", "Nerve", "/crimes", "time for some crimes", 2);

    fun of(me: Me) = if (this == ENERGY) me.energy else me.nerve

    companion object {
        fun byKey(k: String?) = values().firstOrNull { it.key == k }
    }
}

object Alerts {
    private const val CHANNEL = "full_bars"

    fun ensureChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Full energy & nerve", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Tells you when energy or nerve is full"
                }
            )
        }
    }

    fun canExact(c: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Sets (or clears) one alarm per bar at its full_at time. */
    fun schedule(c: Context, me: Me) {
        val am = c.getSystemService(AlarmManager::class.java)
        for (w in Watched.values()) {
            val intent = Intent(c, AlarmReceiver::class.java).setAction("meowpda.full.${w.key}").putExtra("bar", w.key)
            val pi = PendingIntent.getBroadcast(
                c, 100 + w.id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
            val at = w.of(me).fullAt ?: continue
            if (!Prefs.alertOn(c, w.key) || at <= System.currentTimeMillis()) continue
            val fireAt = at + 3_000 // a few seconds of slack so the server agrees it's full
            try {
                if (canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
            }
        }
    }

    fun notifyFull(c: Context, w: Watched, bar: Bar?, test: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(c)
        val open = Intent(c, MainActivity::class.java)
            .putExtra("path", w.path)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            c, 200 + w.id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val amount = bar?.let { " (${it.now}/${it.max})" } ?: ""
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF8DBF3B.toInt())
            .setContentTitle((if (test) "Test: " else "") + "${w.label} is full$amount")
            .setContentText("Don't waste it, ${w.nudge}.")
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        c.getSystemService(NotificationManager::class.java).notify(w.id, n)
    }
}

object Refresh {
    /** Fetches /v1/me, saves it, fires any due alerts and reschedules the alarms. */
    fun runOrThrow(c: Context): Me {
        val key = Prefs.key(c) ?: throw ApiException("key_missing", "No API key set")
        val json = Api.get("me", key)
        val skew = System.currentTimeMillis() - json.optLong("at", System.currentTimeMillis())
        val me = Api.parseMe(json, skew)
        Prefs.saveMe(c, json.toString(), skew)
        check(c, me)
        Alerts.schedule(c, me)
        return me
    }

    /** Background-safe version: never throws. [fromAlarm] is the bar whose alarm just fired, if any. */
    fun run(c: Context, fromAlarm: Watched? = null) {
        try {
            runOrThrow(c)
        } catch (e: Exception) {
            // Offline when the alarm went off: trust the predicted full time rather than miss the alert.
            if (fromAlarm != null && Prefs.armed(c, fromAlarm.key)) {
                Prefs.setArmed(c, fromAlarm.key, false)
                if (Prefs.alertOn(c, fromAlarm.key)) Alerts.notifyFull(c, fromAlarm, null)
            }
        }
    }

    /** Alerts once per fill: a bar must be seen below full before its next "full" alert. */
    private fun check(c: Context, me: Me) {
        for (w in Watched.values()) {
            val bar = w.of(me)
            if (bar.max <= 0) continue
            if (!bar.isFull) {
                Prefs.setArmed(c, w.key, true)
            } else if (Prefs.armed(c, w.key)) {
                Prefs.setArmed(c, w.key, false)
                if (Prefs.alertOn(c, w.key)) Alerts.notifyFull(c, w, bar)
            }
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val w = Watched.byKey(intent.getStringExtra("bar"))
        val pending = goAsync()
        Thread {
            try {
                Refresh.run(app, w)
            } finally {
                pending.finish()
            }
        }.start()
    }
}

class RefreshWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        Refresh.run(applicationContext)
        return Result.success()
    }

    companion object {
        /** Every 15 minutes (Android's minimum), only with a network connection. */
        fun start(c: Context) {
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun stop(c: Context) = WorkManager.getInstance(c).cancelUniqueWork("refresh")
    }
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Alerts.ensureChannel(this)
        if (Prefs.key(this) != null) RefreshWorker.start(this)
    }
}
