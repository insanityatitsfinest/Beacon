package com.beaconshare.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.beaconshare.app.Group
import com.beaconshare.app.Member
import com.beaconshare.app.Perms
import com.beaconshare.app.Prefs

@Composable
fun BeaconTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun BeaconRoot() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var inGroup by remember { mutableStateOf(prefs.groupSecret != null && prefs.name.isNotBlank()) }
    var screen by rememberSaveable { mutableStateOf("main") }

    when {
        !inGroup -> OnboardingScreen(onJoined = { inGroup = true })
        screen == "settings" -> {
            BackHandler { screen = "main" }
            SettingsScreen(
                onBack = { screen = "main" },
                onLeftGroup = {
                    inGroup = false
                    screen = "main"
                },
            )
        }
        else -> MainScreen(onOpenSettings = { screen = "settings" })
    }
    // Invites shared from Messages or pasted in Settings, on any screen
    if (inGroup) PendingInviteDialog()
}

/** Increments every time the app comes back to the foreground (e.g. from a settings page). */
@Composable
fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return tick
}

/** What could stop background sharing from working reliably. */
data class SetupState(
    val background: Boolean,
    val precise: Boolean,
    val notifications: Boolean,
    val battery: Boolean,
) {
    val needsAttention: Boolean
        get() = !background || !precise || !notifications || !battery

    companion object {
        fun read(ctx: Context) = SetupState(
            background = Perms.hasBackground(ctx),
            precise = Perms.hasPrecise(ctx),
            notifications = Perms.hasNotifications(ctx),
            battery = Perms.batteryUnrestricted(ctx),
        )
    }
}

object Fixes {
    fun background(ctx: Context) {
        toast(ctx, "Tap Permissions › Location › Allow all the time")
        Perms.openAppSettings(ctx)
    }

    fun precise(ctx: Context) {
        toast(ctx, "Tap Permissions › Location › turn on Use precise location")
        Perms.openAppSettings(ctx)
    }

    fun notifications(ctx: Context) {
        Perms.openNotificationSettings(ctx)
    }

    fun battery(ctx: Context) {
        Perms.requestBatteryExemption(ctx)
    }
}

@Composable
fun CheckRow(label: String, ok: Boolean, onFix: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = if (ok) "OK" else "Needs attention",
            tint = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (!ok) TextButton(onClick = onFix) { Text("Fix") }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

fun toast(ctx: Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
}

fun shareInvite(ctx: Context) {
    val prefs = Prefs(ctx)
    val secret = prefs.groupSecret ?: return
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, Group.inviteText(secret, prefs.server, prefs.token))
    Perms.launch(ctx, Intent.createChooser(send, "Invite to Beacon"))
}

fun openDirections(ctx: Context, m: Member) {
    val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${m.lat},${m.lon}")
    if (!Perms.launch(ctx, Intent(Intent.ACTION_VIEW, uri))) toast(ctx, "No maps app found")
}
