package com.beaconshare.app

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Turning sharing on and off, and switching groups. */
object Sharing {
    private const val WATCHDOG = "beacon-watchdog"
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Call from the app's screen (foreground). */
    fun start(ctx: Context): Boolean {
        Prefs(ctx).sharing = true
        Notifications.clearResumePrompt(ctx)
        scheduleWatchdog(ctx)
        return try {
            ContextCompat.startForegroundService(ctx, serviceIntent(ctx, LocationService.ACTION_START))
            true
        } catch (e: Exception) {
            BeaconState.status.update { it.copy(lastError = "Couldn't start: ${e.message}") }
            false
        }
    }

    /** Used after a reboot or by the watchdog, when Android is stricter about starting. */
    fun startFromBackground(ctx: Context) {
        val prefs = Prefs(ctx)
        if (!prefs.sharing || prefs.groupSecret == null || LocationService.isRunning) return
        if (!Perms.hasLocation(ctx) || !Perms.hasBackground(ctx)) {
            Notifications.resumePrompt(ctx)
            return
        }
        try {
            ContextCompat.startForegroundService(ctx, serviceIntent(ctx, LocationService.ACTION_START))
        } catch (e: Exception) {
            Notifications.resumePrompt(ctx)
        }
    }

    fun stop(ctx: Context) {
        val prefs = Prefs(ctx)
        prefs.sharing = false
        WorkManager.getInstance(ctx).cancelUniqueWork(WATCHDOG)
        val intent = serviceIntent(ctx, LocationService.ACTION_STOP)
        prefs.groupSecret?.let { intent.putExtra(LocationService.EXTRA_SECRET, it) }
        try {
            ctx.startService(intent)
        } catch (e: Exception) {
            // Service wasn't running and we're in the background; nothing to stop.
        }
    }

    fun restartIfRunning(ctx: Context) {
        if (Prefs(ctx).sharing) start(ctx)
    }

    /**
     * [token] null means the invite didn't include one: keep the current token if it's for
     * the same server (older invite codes), otherwise use none.
     */
    fun joinGroup(ctx: Context, secret: String, server: String, token: String?) {
        val prefs = Prefs(ctx)
        val oldSecret = prefs.groupSecret
        if (oldSecret != null && oldSecret != secret && prefs.sharing) {
            sendStopAsync(prefs, oldSecret)
        }
        val newServer = server.trim().trimEnd('/')
        val newToken = token ?: if (newServer == prefs.server) prefs.token else ""
        prefs.groupSecret = secret
        prefs.server = newServer
        prefs.token = newToken
        prefs.lastServerTime = 0L
        BeaconState.clear(ctx)
        if (prefs.sharing) start(ctx) // sends to the new group right away
    }

    /** Same group, different relay (e.g. moved to your own server). Keeps everyone on the map. */
    fun updateServer(ctx: Context, server: String, token: String?) {
        val prefs = Prefs(ctx)
        val newServer = server.trim().trimEnd('/')
        val newToken = token ?: if (newServer == prefs.server) prefs.token else ""
        prefs.server = newServer
        prefs.token = newToken
        prefs.lastServerTime = 0L
        BeaconState.syncError.value = null
        restartIfRunning(ctx)
    }

    fun leaveGroup(ctx: Context) {
        val prefs = Prefs(ctx)
        if (prefs.sharing) stop(ctx)
        prefs.groupSecret = null
        prefs.lastServerTime = 0L
        BeaconState.clear(ctx)
    }

    private fun sendStopAsync(prefs: Prefs, secret: String) {
        val server = prefs.server
        val token = prefs.token
        val msg = Wire.stop(prefs.deviceId, prefs.name, System.currentTimeMillis())
        bg.launch {
            try {
                Relay.publish(server, token, Group.topic(secret), Group.encrypt(secret, msg))
            } catch (e: Exception) {
                // Best effort
            }
        }
    }

    private fun scheduleWatchdog(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<WatchdogWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(ctx)
            .enqueueUniquePeriodicWork(WATCHDOG, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private fun serviceIntent(ctx: Context, action: String) =
        Intent(ctx, LocationService::class.java).setAction(action)
}
