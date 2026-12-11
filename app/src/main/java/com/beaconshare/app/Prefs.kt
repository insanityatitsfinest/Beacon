package com.beaconshare.app

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/** Everything Beacon remembers on this phone. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("beacon", Context.MODE_PRIVATE)

    /** Random ID for this phone, so the group can tell members apart. */
    val deviceId: String
        get() = synchronized(LOCK) {
            sp.getString(K_DEVICE, null) ?: UUID.randomUUID().toString()
                .replace("-", "").substring(0, 16)
                .also { sp.edit().putString(K_DEVICE, it).commit() }
        }

    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) { sp.edit().putString("name", v.trim()).apply() }

    /** The group's shared secret. Encryption key and relay topic are both derived from it. */
    var groupSecret: String?
        get() = sp.getString("group_secret", null)
        set(v) { sp.edit().putString("group_secret", v).commit() }

    var server: String
        get() = sp.getString("server", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER
        set(v) { sp.edit().putString("server", v.trim().trimEnd('/')).apply() }

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(v) { sp.edit().putString("token", v.trim()).apply() }

    var intervalSec: Int
        get() = sp.getInt("interval_sec", 120)
        set(v) { sp.edit().putInt("interval_sec", v).apply() }

    var highAccuracy: Boolean
        get() = sp.getBoolean("high_accuracy", false)
        set(v) { sp.edit().putBoolean("high_accuracy", v).apply() }

    /** True while the person wants to be sharing. Survives reboots. */
    var sharing: Boolean
        get() = sp.getBoolean("sharing", false)
        set(v) { sp.edit().putBoolean("sharing", v).commit() }

    /** Relay timestamp (seconds) of the newest message we've read. */
    var lastServerTime: Long
        get() = sp.getLong("last_server_time", 0L)
        set(v) { sp.edit().putLong("last_server_time", v).apply() }

    var lastSentAt: Long
        get() = sp.getLong("last_sent_at", 0L)
        set(v) { sp.edit().putLong("last_sent_at", v).apply() }

    var membersJson: String?
        get() = sp.getString("members", null)
        set(v) { sp.edit().putString("members", v).apply() }

    var bgPrompted: Boolean
        get() = sp.getBoolean("bg_prompted", false)
        set(v) { sp.edit().putBoolean("bg_prompted", v).apply() }

    var lastPromptAt: Long
        get() = sp.getLong("last_prompt_at", 0L)
        set(v) { sp.edit().putLong("last_prompt_at", v).apply() }

    companion object {
        const val DEFAULT_SERVER = "https://ntfy.sh"
        private const val K_DEVICE = "device_id"
        private val LOCK = Any()
    }
}
