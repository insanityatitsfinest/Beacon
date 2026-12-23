package com.beaconshare.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

object Notifications {
    private const val CHANNEL_SHARING = "sharing"
    private const val CHANNEL_ALERTS = "alerts"
    const val ID_SHARING = 1
    private const val ID_RESUME = 2

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun ensureChannels(ctx: Context) {
        nm(ctx).createNotificationChannel(
            NotificationChannel(CHANNEL_SHARING, "Location sharing", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Beacon is sharing your location"
                setShowBadge(false)
            },
        )
        nm(ctx).createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When location sharing needs your attention"
            },
        )
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx,
        0,
        Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** The persistent notification Android requires while sharing in the background. */
    fun sharing(ctx: Context, text: String): Notification {
        val stop = PendingIntent.getService(
            ctx,
            1,
            Intent(ctx, LocationService::class.java).setAction(LocationService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(ctx, CHANNEL_SHARING)
            .setSmallIcon(R.drawable.ic_stat_beacon)
            .setContentTitle("Sharing your location")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(ctx))
            .addAction(0, "Stop sharing", stop)
            .build()
    }

    fun update(ctx: Context, text: String) {
        nm(ctx).notify(ID_SHARING, sharing(ctx, text))
    }

    /** Shown when Android wouldn't let Beacon restart on its own. At most every 3 hours. */
    fun resumePrompt(ctx: Context) {
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()
        if (now - prefs.lastPromptAt < 3 * 60 * 60 * 1000L) return
        prefs.lastPromptAt = now
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_beacon)
            .setContentTitle("Location sharing is paused")
            .setContentText("Tap to open Beacon and resume.")
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        nm(ctx).notify(ID_RESUME, n)
    }

    fun clearResumePrompt(ctx: Context) {
        nm(ctx).cancel(ID_RESUME)
        Prefs(ctx).lastPromptAt = 0L
    }
}
