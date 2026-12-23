package com.beaconshare.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray

data class ShareStatus(
    val running: Boolean = false,
    val lastSentAt: Long = 0L,
    val lastError: String? = null,
)

/** In-memory state shared by the screen and the background service. */
object BeaconState {
    @Volatile private var loaded = false

    val members = MutableStateFlow<Map<String, Member>>(emptyMap())
    val status = MutableStateFlow(ShareStatus())
    val syncError = MutableStateFlow<String?>(null)

    /** Text shared into the app (e.g. an invite from Messages), waiting to be handled. */
    val pendingInvite = MutableStateFlow<String?>(null)

    @Synchronized
    fun init(ctx: Context) {
        if (loaded) return
        loaded = true
        val prefs = Prefs(ctx)
        val map = mutableMapOf<String, Member>()
        prefs.membersJson?.let { s ->
            try {
                val arr = JSONArray(s)
                for (i in 0 until arr.length()) {
                    Member.fromJson(arr.getJSONObject(i))?.let { map[it.id] = it }
                }
            } catch (e: Exception) {
                // Start fresh if the cache is unreadable
            }
        }
        members.value = map
        status.value = ShareStatus(running = false, lastSentAt = prefs.lastSentAt)
    }

    /** Keeps whichever position is newer. */
    fun upsert(ctx: Context, m: Member) {
        var changed = false
        members.update { map ->
            val old = map[m.id]
            if (old != null && old.time >= m.time) {
                map
            } else {
                changed = true
                map + (m.id to m)
            }
        }
        if (changed) persist(ctx)
    }

    fun markStopped(ctx: Context, id: String, ts: Long) {
        var changed = false
        members.update { map ->
            val old = map[id]
            if (old == null || old.time > ts) {
                map
            } else {
                changed = true
                map + (id to old.copy(active = false, time = ts))
            }
        }
        if (changed) persist(ctx)
    }

    fun remove(ctx: Context, id: String) {
        members.update { it - id }
        persist(ctx)
    }

    fun clear(ctx: Context) {
        members.value = emptyMap()
        persist(ctx)
    }

    private fun persist(ctx: Context) {
        val arr = JSONArray()
        members.value.values.forEach { arr.put(it.toJson()) }
        Prefs(ctx).membersJson = arr.toString()
    }
}
