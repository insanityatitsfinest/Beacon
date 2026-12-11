package com.beaconshare.app

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service that keeps reading your location and posting it
 * (encrypted) to the group, even when the app is closed or the screen is off.
 */
class LocationService : Service() {

    companion object {
        const val ACTION_START = "com.beaconshare.app.START"
        const val ACTION_STOP = "com.beaconshare.app.STOP"
        const val EXTRA_SECRET = "secret"
        private const val TAG = "BeaconService"

        @Volatile
        var isRunning = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Only the newest unsent fix matters, so older ones are dropped. */
    private val outbox = Channel<Location>(Channel.CONFLATED)

    private lateinit var prefs: Prefs
    private lateinit var fused: FusedLocationProviderClient
    private var intervalMs = 120_000L
    private var lastQueuedAt = 0L

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { onFix(it) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        BeaconState.init(this)
        Notifications.ensureChannels(this)
        fused = LocationServices.getFusedLocationProviderClient(this)
        scope.launch {
            for (loc in outbox) send(loc)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSharing(startId, intent?.getStringExtra(EXTRA_SECRET) ?: prefs.groupSecret)
            return START_NOT_STICKY
        }

        // Always enter the foreground first: Android requires it after startForegroundService().
        val foreground = goForeground()
        val canRun = prefs.sharing && prefs.groupSecret != null && Perms.hasLocation(this)
        if (!foreground || !canRun) {
            isRunning = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startUpdates()
        // If Android kills the service, ask it to restart us.
        return START_STICKY
    }

    private fun goForeground(): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, Notifications.ID_SHARING, Notifications.sharing(this, statusText()), type)
        true
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't enter foreground", e)
        BeaconState.status.update { it.copy(running = false, lastError = "Android paused sharing. Open Beacon to resume.") }
        Notifications.resumePrompt(this)
        false
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        intervalMs = prefs.intervalSec.coerceAtLeast(15) * 1000L
        val priority = if (prefs.highAccuracy) Priority.PRIORITY_HIGH_ACCURACY
        else Priority.PRIORITY_BALANCED_POWER_ACCURACY
        val request = LocationRequest.Builder(priority, intervalMs)
            .setMinUpdateIntervalMillis((intervalMs / 2).coerceAtLeast(10_000L))
            .setWaitForAccurateLocation(false)
            .build()

        fused.removeLocationUpdates(callback)
        fused.requestLocationUpdates(request, callback, Looper.getMainLooper())
            .addOnFailureListener { e ->
                BeaconState.status.update { it.copy(lastError = "Location unavailable: ${e.message}") }
            }

        // Send the first fix right away instead of waiting a full interval.
        lastQueuedAt = 0L
        fused.lastLocation.addOnSuccessListener { loc ->
            if (loc != null && System.currentTimeMillis() - loc.time < 2 * 60_000L) onFix(loc)
        }

        isRunning = true
        BeaconState.status.update { it.copy(running = true, lastError = null) }
        refreshNotification()
    }

    private fun onFix(loc: Location) {
        // Show yourself on your own map immediately.
        BeaconState.upsert(this, selfMember(loc))
        val now = SystemClock.elapsedRealtime()
        if (lastQueuedAt == 0L || now - lastQueuedAt >= intervalMs - 5_000L) {
            lastQueuedAt = now
            outbox.trySend(loc)
        }
    }

    private suspend fun send(loc: Location) {
        val secret = prefs.groupSecret ?: return
        val wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "beacon:send")
        wakeLock.acquire(45_000L)
        try {
            val body = Group.encrypt(secret, selfMember(loc).toJson().toString())
            val topic = Group.topic(secret)
            var error: String? = null
            for (attempt in 1..3) {
                try {
                    Relay.publish(prefs.server, prefs.token, topic, body)
                    error = null
                    break
                } catch (e: Exception) {
                    error = Relay.friendly(e)
                    if (attempt < 3) delay(3_000L * attempt)
                }
            }
            if (error == null) {
                val now = System.currentTimeMillis()
                prefs.lastSentAt = now
                BeaconState.status.update { it.copy(lastSentAt = now, lastError = null) }
            } else {
                BeaconState.status.update { it.copy(lastError = error) }
            }
            refreshNotification()
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun stopSharing(startId: Int, secret: String?) {
        prefs.sharing = false
        isRunning = false
        try {
            fused.removeLocationUpdates(callback)
        } catch (e: Exception) {
            // Not started
        }
        BeaconState.status.update { it.copy(running = false, lastError = null) }
        val now = System.currentTimeMillis()
        BeaconState.markStopped(this, prefs.deviceId, now)

        // Tell the group we stopped, then shut down (unless sharing was turned back on meanwhile).
        val msg = Wire.stop(prefs.deviceId, prefs.name, now)
        scope.launch {
            if (secret != null) {
                try {
                    Relay.publish(prefs.server, prefs.token, Group.topic(secret), Group.encrypt(secret, msg))
                } catch (e: Exception) {
                    // Best effort
                }
            }
            withContext(Dispatchers.Main) {
                if (!prefs.sharing) {
                    ServiceCompat.stopForeground(this@LocationService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
            }
        }
    }

    private fun selfMember(loc: Location): Member {
        val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
        return Member(
            id = prefs.deviceId,
            name = prefs.name.ifBlank { "Me" },
            lat = loc.latitude,
            lon = loc.longitude,
            acc = if (loc.hasAccuracy()) loc.accuracy else 0f,
            speed = if (loc.hasSpeed()) loc.speed else 0f,
            battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            charging = bm.isCharging,
            time = loc.time,
            intervalSec = prefs.intervalSec,
            active = true,
        )
    }

    private fun statusText(): String {
        val st = BeaconState.status.value
        val every = "Every ${Format.interval(prefs.intervalSec)}"
        return when {
            st.lastError != null -> "$every · send failed, retrying"
            st.lastSentAt > 0 -> "$every · last sent ${Format.clock(st.lastSentAt)}"
            else -> "$every · getting your location…"
        }
    }

    private fun refreshNotification() {
        if (!prefs.sharing) return
        Notifications.update(this, statusText())
    }

    override fun onDestroy() {
        isRunning = false
        try {
            fused.removeLocationUpdates(callback)
        } catch (e: Exception) {
            // Ignore
        }
        scope.cancel()
        BeaconState.status.update { it.copy(running = false) }
        super.onDestroy()
    }
}
