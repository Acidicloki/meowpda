package com.acidicloki.meowpda

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home-screen widget: the four bars and when each will be full.
 * Shows clock times ("full 11:47 PM") rather than countdowns, so it stays correct between updates.
 */
class BarsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, Prefs.loadMe(context))
    }

    companion object {
        private val rows = listOf(
            Triple(R.id.w_energy_val, R.id.w_energy_bar, R.id.w_energy_eta),
            Triple(R.id.w_nerve_val, R.id.w_nerve_bar, R.id.w_nerve_eta),
            Triple(R.id.w_life_val, R.id.w_life_bar, R.id.w_life_eta),
            Triple(R.id.w_happy_val, R.id.w_happy_bar, R.id.w_happy_eta),
        )

        fun update(c: Context, me: Me?) {
            val mgr = AppWidgetManager.getInstance(c)
            val ids = mgr.getAppWidgetIds(ComponentName(c, BarsWidget::class.java))
            if (ids.isEmpty()) return
            val rv = RemoteViews(c.packageName, R.layout.widget_bars)

            val open = PendingIntent.getActivity(
                c, 300, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            rv.setOnClickPendingIntent(R.id.w_root, open)

            val clock = SimpleDateFormat("h:mm a", Locale.getDefault())
            if (me == null) {
                rv.setTextViewText(R.id.w_title, "MeowPDA")
                rv.setTextViewText(R.id.w_updated, "Open the app to sign in")
            } else {
                rv.setTextViewText(R.id.w_title, "${me.name} · Lv ${me.level}")
                rv.setTextViewText(R.id.w_updated, "as of " + clock.format(Date(Prefs.lastFetch(c))))
                val bars = listOf(me.energy, me.nerve, me.health, me.happiness)
                for ((i, ids3) in rows.withIndex()) {
                    val b = bars[i]
                    val (valId, barId, etaId) = ids3
                    rv.setTextViewText(valId, "${b.now}/${b.max}")
                    rv.setProgressBar(barId, b.max.coerceAtLeast(1), b.now.coerceIn(0, b.max.coerceAtLeast(1)), false)
                    val at = b.fullAt
                    rv.setTextViewText(
                        etaId,
                        when {
                            b.isFull || at == null -> "Full"
                            at <= System.currentTimeMillis() -> "Full now"
                            else -> "full " + clock.format(Date(at))
                        }
                    )
                }
            }
            mgr.updateAppWidget(ids, rv)
        }
    }
}
