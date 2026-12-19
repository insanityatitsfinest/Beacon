package com.beaconshare.app.ui

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.beaconshare.app.BeaconState
import com.beaconshare.app.Format
import com.beaconshare.app.Group
import com.beaconshare.app.Perms
import com.beaconshare.app.Prefs
import com.beaconshare.app.Sharing

private val INTERVALS = listOf(30, 60, 120, 300, 600, 900)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onLeftGroup: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val clipboard = LocalClipboardManager.current
    val tick = rememberResumeTick()
    val setup = remember(tick) { SetupState.read(ctx) }

    var name by remember { mutableStateOf(prefs.name) }
    var interval by remember { mutableIntStateOf(prefs.intervalSec) }
    var highAccuracy by remember { mutableStateOf(prefs.highAccuracy) }
    var server by remember { mutableStateOf(prefs.server) }
    var token by remember { mutableStateOf(prefs.token) }
    var savedTick by remember { mutableIntStateOf(0) }
    var confirmLeave by remember { mutableStateOf(false) }

    val serverDirty = remember(server, token, savedTick) {
        server.trim().trimEnd('/') != prefs.server || token.trim() != prefs.token
    }
    // HTTPS only: the access token travels with every request.
    val serverValid = server.trim().startsWith("https://")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("You")
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it.take(40)
                    if (it.isNotBlank()) prefs.name = it.take(40)
                },
                label = { Text("Your name") },
                supportingText = { Text("Shown to your group from your next update.") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            SectionTitle("Updates")
            Text("Send my location every", style = MaterialTheme.typography.bodyMedium)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (sec in INTERVALS) {
                    FilterChip(
                        selected = interval == sec,
                        onClick = {
                            interval = sec
                            prefs.intervalSec = sec
                            Sharing.restartIfRunning(ctx)
                        },
                        label = { Text(Format.interval(sec)) },
                    )
                }
            }
            Text(
                "More often keeps the map fresher but uses more battery. 2 min is a good balance.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("High-accuracy GPS", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Pinpoint location, more battery. Off uses Wi-Fi, cell towers and occasional GPS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = highAccuracy,
                    onCheckedChange = {
                        highAccuracy = it
                        prefs.highAccuracy = it
                        Sharing.restartIfRunning(ctx)
                    },
                )
            }

            SectionTitle("Background sharing")
            Text(
                "Android and phone makers stop background apps to save battery. Fix anything marked here so sharing keeps running.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CheckRow("Location: Allow all the time", setup.background) { Fixes.background(ctx) }
            CheckRow("Precise location", setup.precise) { Fixes.precise(ctx) }
            CheckRow("Battery: unrestricted", setup.battery) { Fixes.battery(ctx) }
            CheckRow("Notifications allowed", setup.notifications) { Fixes.notifications(ctx) }
            if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
                Text(
                    "Samsung: also go to Settings › Battery › Background usage limits › Never sleeping apps and add Beacon.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { Perms.openAppSettings(ctx) }) { Text("Open Beacon's app settings") }
            }

            SectionTitle("Group")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { shareInvite(ctx) }) { Text("Invite someone") }
                OutlinedButton(onClick = {
                    val secret = prefs.groupSecret ?: return@OutlinedButton
                    clipboard.setText(AnnotatedString(Group.shareCode(secret, prefs.server, prefs.token)))
                    toast(ctx, "Invite code copied")
                }) { Text("Copy code") }
            }
            OutlinedButton(onClick = {
                val copied = clipboard.getText()?.text
                if (copied.isNullOrBlank()) toast(ctx, "Copy an invite message first, then tap this again")
                else BeaconState.pendingInvite.value = copied
            }) { Text("Paste an invite") }
            Text(
                "Got a new invite (another group, or your group on a new relay)? Copy it, then tap Paste an invite.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Anyone with the invite code can see the group (and use your server's access token, if you set one), so only send it to people you trust.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { confirmLeave = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Leave group") }

            SectionTitle("Relay server")
            Text(
                "Beacon passes encrypted locations through an ntfy server. ntfy.sh is free and needs no account, " +
                    "or you can run your own. Everyone in the group must use the same server; invite codes include it and the token.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                label = { Text("Server URL") },
                singleLine = true,
                isError = !serverValid,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("Access token (optional)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = serverDirty && serverValid,
                    onClick = {
                        prefs.server = server
                        prefs.token = token
                        prefs.lastServerTime = 0L
                        server = prefs.server
                        savedTick++
                        Sharing.restartIfRunning(ctx)
                        toast(ctx, "Server saved. Send everyone a new invite code.")
                    },
                ) { Text("Save server") }
                if (server.trim().trimEnd('/') != Prefs.DEFAULT_SERVER) {
                    TextButton(onClick = { server = Prefs.DEFAULT_SERVER; token = "" }) { Text("Use ntfy.sh") }
                }
            }

            SectionTitle("Privacy")
            Text(
                "Your location is encrypted on this phone with AES-256-GCM before it leaves. " +
                    "The relay only ever sees scrambled data; only phones with your group's code can read it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Beacon ${appVersion(ctx)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave this group?") },
            text = { Text("You'll stop sharing and won't see anyone in it. You can rejoin with an invite code.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLeave = false
                    Sharing.leaveGroup(ctx)
                    onLeftGroup()
                }) { Text("Leave") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) { Text("Cancel") }
            },
        )
    }
}

@Suppress("DEPRECATION")
private fun appVersion(ctx: android.content.Context): String = try {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
} catch (e: Exception) {
    ""
}
