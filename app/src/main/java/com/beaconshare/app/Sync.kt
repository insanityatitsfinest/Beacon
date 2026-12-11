package com.beaconshare.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Pulls the group's latest positions from the relay. Runs while the app is open. */
object Sync {
    private val mutex = Mutex()

    suspend fun poll(ctx: Context) {
        val app = ctx.applicationContext
        withContext(Dispatchers.IO) {
            mutex.withLock { pollLocked(app) }
        }
    }

    private fun pollLocked(ctx: Context) {
        val prefs = Prefs(ctx)
        val secret = prefs.groupSecret ?: return
        BeaconState.init(ctx)
        val since = if (prefs.lastServerTime > 0) prefs.lastServerTime.toString() else "12h"
        try {
            val msgs = Relay.poll(prefs.server, prefs.token, Group.topic(secret), since)
            if (prefs.groupSecret != secret) return // switched groups mid-poll
            var newest = prefs.lastServerTime
            for (m in msgs) {
                if (m.time > newest) newest = m.time
                Group.decrypt(secret, m.body)?.let { Wire.apply(ctx, it) }
            }
            prefs.lastServerTime = newest
            BeaconState.syncError.value = null
        } catch (e: Exception) {
            BeaconState.syncError.value = Relay.friendly(e)
        }
    }
}
