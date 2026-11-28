package com.supernova.meydan.data

import android.content.Context
import android.content.SharedPreferences
import com.supernova.meydan.BuildConfig
import org.json.JSONObject

/**
 * Who is logged in, the API token and a few small settings, kept in
 * SharedPreferences. Everything else (grounds, bookings, alerts) lives in
 * the SQLite database (MeydanDb).
 */
object Session {

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.getSharedPreferences("meydan_session", Context.MODE_PRIVATE)
    }

    /** Token from login/register. Sent to the server as X-Auth-Token. */
    var token: String?
        get() = prefs.getString("token", null)
        set(value) = prefs.edit().putString("token", value).apply()

    val isLoggedIn: Boolean get() = token != null

    /** The logged-in user (as returned by the API). */
    var user: User?
        get() = prefs.getString("user", null)?.let { User.from(JSONObject(it)) }
        set(value) = prefs.edit().putString("user", value?.toJson()?.toString()).apply()

    val userId: Int get() = user?.id ?: 0

    /** Profile numbers from the last sync. */
    var stats: JSONObject
        get() = JSONObject(prefs.getString("stats", "{}")!!)
        set(value) = prefs.edit().putString("stats", value.toString()).apply()

    /** server_time of the last successful pull; sent as "since" next time. */
    var lastSyncAt: String?
        get() = prefs.getString("last_sync_at", null)
        set(value) = prefs.edit().putString("last_sync_at", value).apply()

    /** When the phone last finished a sync (phone clock, only for display). */
    var lastSyncMillis: Long
        get() = prefs.getLong("last_sync_millis", 0)
        set(value) = prefs.edit().putLong("last_sync_millis", value).apply()

    /** Owner home numbers, kept so the screen still shows something offline. */
    var ownerSummary: JSONObject?
        get() = prefs.getString("owner_summary", null)?.let { JSONObject(it) }
        set(value) = prefs.edit().putString("owner_summary", value?.toString()).apply()

    /** Push notifications switch on the Profile screen. */
    var pushEnabled: Boolean
        get() = prefs.getBoolean("push_enabled", true)
        set(value) = prefs.edit().putBoolean("push_enabled", value).apply()

    /** Server address. Long-press the "Log in" button to change it (e.g. laptop IP on a real phone). */
    var baseUrl: String
        get() = prefs.getString("base_url", null) ?: BuildConfig.BASE_URL
        set(value) {
            var url = value.trim()
            if (!url.startsWith("http")) url = "http://$url"
            if (!url.endsWith("/")) url += "/"
            prefs.edit().putString("base_url", url).apply()
        }

    fun saveLogin(user: User, token: String) {
        this.token = token
        this.user = user
    }

    /** Log out: forget the user and everything synced for them. */
    fun clear() {
        val url = prefs.getString("base_url", null)
        prefs.edit().clear().apply()
        if (url != null) prefs.edit().putString("base_url", url).apply()
    }
}
