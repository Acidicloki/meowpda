package com.acidicloki.meowpda

import android.content.Context
import org.json.JSONObject

object Prefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("meowpda", Context.MODE_PRIVATE)

    fun key(c: Context): String? = p(c).getString("key", null)
    fun setKey(c: Context, key: String?) = p(c).edit().apply {
        if (key == null) remove("key").remove("me") else putString("key", key)
    }.apply()

    fun saveMe(c: Context, json: String, skew: Long) = p(c).edit()
        .putString("me", json)
        .putLong("skew", skew)
        .putLong("fetched", System.currentTimeMillis())
        .apply()

    fun loadMe(c: Context): Me? {
        val raw = p(c).getString("me", null) ?: return null
        return runCatching { Api.parseMe(JSONObject(raw), p(c).getLong("skew", 0)) }.getOrNull()
    }

    fun lastFetch(c: Context) = p(c).getLong("fetched", 0)

    /** Whether alerts for this bar ("energy" / "nerve") are switched on. Default on. */
    fun alertOn(c: Context, bar: String) = p(c).getBoolean("alert_$bar", true)
    fun setAlert(c: Context, bar: String, on: Boolean) = p(c).edit().putBoolean("alert_$bar", on).apply()

    /** Armed = we've seen this bar below full since the last alert, so the next "full" is worth telling you about. */
    fun armed(c: Context, bar: String) = p(c).getBoolean("armed_$bar", false)
    fun setArmed(c: Context, bar: String, v: Boolean) = p(c).edit().putBoolean("armed_$bar", v).apply()
}
