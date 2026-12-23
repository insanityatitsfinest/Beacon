package com.beaconshare.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Resumes sharing after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Sharing.startFromBackground(context)
    }
}

/** Every 15 minutes: if sharing should be on but the service died, bring it back. */
class WatchdogWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Sharing.startFromBackground(applicationContext)
        return Result.success()
    }
}
