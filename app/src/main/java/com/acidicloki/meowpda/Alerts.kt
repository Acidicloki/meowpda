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
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Every alert type, each with its own on/off switch (all on by default). */
enum class Kind(val key: String, val label: String) {
    ENERGY("energy", "Energy is full"),
    NERVE("nerve", "Nerve is full"),
    RELEASE("release", "Out of jail or the vet"),
    COOLDOWNS("cooldowns", "Item and crew cooldowns end"),
    HEIST("heist", "Heist crew is back"),
}

/** A moment in the future worth a notification (jail/vet release, a cooldown ending). */
data class Timer(val id: String, val kind: String, val title: String, val text: String, val path: String, val at: Long) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("title", title).put("text", text).put("path", path).put("at", at)

    companion object {
        fun fromJson(o: JSONObject) = Timer(
            o.getString("id"), o.getString("kind"), o.optString("title"), o.optString("text"), o.optString("path", "/"), o.getLong("at")
        )

        fun from(me: Me): List<Timer> {
            val out = mutableListOf<Timer>()
            me.jailUntil?.let { out += Timer("jail", Kind.RELEASE.key, "You're out of Purrgatory", "Back on the streets.", "/", it) }
            me.vetUntil?.let { out += Timer("vet", Kind.RELEASE.key, "You're out of the vet", "Patched up and ready to go.", "/", it) }
            for (cd in me.cooldowns) {
                val (path, text) = when (cd.label) {
                    "Crew" -> "/crew" to "You can act for your crew again."
                    else -> "/purrse" to "You can use it again."
                }
                out += Timer("cd:${cd.label}", Kind.COOLDOWNS.key, "${cd.label} cooldown is over", text, path, cd.until)
            }
            return out
        }
    }
}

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
        val amount = bar?.let { " (${it.now}/${it.max})" } ?: ""
        notify(c, w.id, (if (test) "Test: " else "") + "${w.label} is full$amount", "Don't waste it, ${w.nudge}.", w.path)
    }

    fun notify(c: Context, id: Int, title: String, text: String, path: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(c)
        val open = Intent(c, MainActivity::class.java)
            .putExtra("path", path)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            c, 200 + id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFF8DBF3B.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        c.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    /** One alarm for the soonest timer whose alert type is switched on. */
    fun scheduleTimers(c: Context, timers: List<Timer>) {
        val am = c.getSystemService(AlarmManager::class.java)
        val intent = Intent(c, AlarmReceiver::class.java).setAction("meowpda.timer").putExtra("bar", "timer")
        val pi = PendingIntent.getBroadcast(c, 150, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        val next = timers.filter { Prefs.alertOn(c, it.kind) && it.at > System.currentTimeMillis() }.minOfOrNull { it.at } ?: return
        val fireAt = next + 3_000
        try {
            if (canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pi)
        }
    }

    fun timerId(t: Timer) = 10 + (t.id.hashCode() and 0x7FFF)
}

object Refresh {
    /** Fetches /v1/me, saves it, fires any due alerts and reschedules the alarms. */
    fun runOrThrow(c: Context): Me {
        val key = Prefs.key(c) ?: throw ApiException("key_missing", "No API key set")
        val json = Api.get("me", key)
        val skew = System.currentTimeMillis() - json.optLong("at", System.currentTimeMillis())
        val me = Api.parseMe(json, skew)
        Prefs.saveMe(c, json.toString(), skew)
        val now = System.currentTimeMillis()
        fireDueTimers(c, now)
        val timers = Timer.from(me).filter { it.at > now }
        Prefs.setTimers(c, timers)
        checkHeist(c, me.busy)
        check(c, me)
        Alerts.schedule(c, me)
        Alerts.scheduleTimers(c, timers)
        runCatching { BarsWidget.update(c, me) }
        return me
    }

    /** Fires timers saved last time that have now passed (jail/vet release, cooldowns). */
    private fun fireDueTimers(c: Context, now: Long) {
        val (due, rest) = Prefs.timers(c).partition { it.at <= now + 5_000 }
        for (t in due) if (Prefs.alertOn(c, t.kind)) Alerts.notify(c, Alerts.timerId(t), t.title, t.text, t.path)
        Prefs.setTimers(c, rest)
    }

    /** The API has no heist end time, so spot "busy with a heist" turning into "not busy". */
    private fun checkHeist(c: Context, busy: String?) {
        val was = Prefs.lastBusy(c)
        Prefs.setLastBusy(c, busy)
        val wasHeist = was?.contains("heist", ignoreCase = true) == true
        val isHeist = busy?.contains("heist", ignoreCase = true) == true
        if (wasHeist && !isHeist && Prefs.alertOn(c, Kind.HEIST.key)) {
            Alerts.notify(c, 4, "Your heist crew is back", "See how the job went.", "/heists")
        }
    }

    /** Background-safe version: never throws. [fromAlarm] is the bar whose alarm just fired, if any. */
    fun run(c: Context, fromAlarm: Watched? = null, timerAlarm: Boolean = false) {
        try {
            runOrThrow(c)
        } catch (e: Exception) {
            if (timerAlarm) {
                // Offline: the saved end times are still right, so fire the ones that have passed.
                fireDueTimers(c, System.currentTimeMillis())
                Alerts.scheduleTimers(c, Prefs.timers(c))
            }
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
        val which = intent.getStringExtra("bar")
        val w = Watched.byKey(which)
        val pending = goAsync()
        Thread {
            try {
                Refresh.run(app, w, timerAlarm = which == "timer")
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
