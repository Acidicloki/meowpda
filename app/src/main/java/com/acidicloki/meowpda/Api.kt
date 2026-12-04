package com.acidicloki.meowpda

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val code: String, message: String) : Exception(message)

data class Bar(val now: Int, val max: Int, val fullAt: Long?) {
    val isFull get() = now >= max
}

data class Cooldown(val label: String, val until: Long)

data class Me(
    val name: String,
    val level: Int,
    val cash: Long,
    val bank: Long,
    val energy: Bar,
    val nerve: Bar,
    val health: Bar,
    val happiness: Bar,
    val busy: String?,
    val jailUntil: Long?,
    val vetUntil: Long?,
    val cooldowns: List<Cooldown>,
    val mewsUnread: Int,
    val gym: String?,
    val home: String?,
)

/**
 * Read-only client for the official MeowStreets API (https://meowstreets.com/api-docs/).
 * GET only, key sent as a Bearer header, never in the URL.
 */
object Api {
    private const val BASE = "https://meowstreets.com/api/v1/"

    fun get(path: String, key: String): JSONObject {
        val conn = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "MeowPDA/1.0 (personal)")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                ?: throw ApiException("http_$code", "Server said HTTP $code")
            val body = stream.bufferedReader().use { it.readText() }
            val json = try {
                JSONObject(body)
            } catch (e: Exception) {
                throw ApiException("http_$code", "Unexpected reply (HTTP $code)")
            }
            if (!json.optBoolean("ok")) {
                val err = json.optJSONObject("error")
                val errCode = err?.optString("code").orEmpty().ifBlank { "http_$code" }
                val msg = err?.optString("message").orEmpty().ifBlank { "HTTP $code" }
                throw ApiException(errCode, friendly(errCode, msg))
            }
            return json
        } finally {
            conn.disconnect()
        }
    }

    private fun friendly(code: String, msg: String) = when (code) {
        "key_invalid" -> "That key doesn't work (wrong, or revoked)."
        "key_missing" -> "No key was sent."
        "key_level" -> "This key's level can't read your own cat. Make a Self key."
        "rate_limited" -> "Too many requests. Try again in a minute."
        "suspended" -> "This account is suspended."
        else -> msg
    }

    /** Checks a key and returns the owner's name. */
    fun checkKey(key: String): String {
        val d = get("key", key).getJSONObject("data")
        val level = d.optString("level")
        if (level != "self" && level != "crew") {
            throw ApiException("key_level", "This is a \"$level\" key. Make a Self key on the Account page.")
        }
        return d.optJSONObject("owner")?.optString("name").orEmpty()
    }

    /**
     * [skew] = local clock minus server clock, so server timestamps + skew = local timestamps.
     */
    fun parseMe(json: JSONObject, skew: Long): Me {
        fun time(o: JSONObject?, k: String): Long? =
            if (o == null || !o.has(k) || o.isNull(k)) null else o.optLong(k) + skew

        fun str(o: JSONObject?, k: String): String? =
            if (o == null || !o.has(k) || o.isNull(k)) null else o.optString(k).takeIf { it.isNotBlank() }

        val d = json.getJSONObject("data")
        val bars = d.optJSONObject("bars") ?: JSONObject()
        fun bar(k: String): Bar {
            val b = bars.optJSONObject(k) ?: JSONObject()
            return Bar(b.optInt("now"), b.optInt("max"), time(b, "full_at"))
        }

        val cds = mutableListOf<Cooldown>()
        d.optJSONObject("cooldowns")?.let { c ->
            time(c, "crew_until")?.let { cds += Cooldown("Crew", it) }
            time(c, "energy_boost_until")?.let { cds += Cooldown("Energy boost", it) }
            c.optJSONArray("items")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val until = time(item, "until") ?: continue
                    cds += Cooldown(pretty(item.optString("item")), until)
                }
            }
        }

        val status = d.optJSONObject("status")
        return Me(
            name = d.optString("name"),
            level = d.optInt("level"),
            cash = d.optLong("cash"),
            bank = d.optLong("bank"),
            energy = bar("energy"),
            nerve = bar("nerve"),
            health = bar("health"),
            happiness = bar("happiness"),
            busy = str(status, "busy"),
            jailUntil = time(status, "jail_until"),
            vetUntil = time(status, "vet_until"),
            cooldowns = cds,
            mewsUnread = d.optInt("mews_unread"),
            gym = str(d.optJSONObject("gym"), "name"),
            home = str(d, "home"),
        )
    }

    private fun pretty(id: String) =
        id.replace('_', ' ').replaceFirstChar { it.uppercase() }.ifBlank { "Item" }
}
