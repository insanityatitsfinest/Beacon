package com.beaconshare.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beaconshare.app.BeaconState
import com.beaconshare.app.Format
import com.beaconshare.app.Group
import com.beaconshare.app.Member
import com.beaconshare.app.Perms
import com.beaconshare.app.Prefs
import com.beaconshare.app.ShareStatus
import com.beaconshare.app.Sharing
import com.beaconshare.app.Sync
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val selfId = remember { prefs.deviceId }

    val membersMap by BeaconState.members.collectAsStateWithLifecycle()
    val status by BeaconState.status.collectAsStateWithLifecycle()
    val syncError by BeaconState.syncError.collectAsStateWithLifecycle()
    val pending by BeaconState.pendingInvite.collectAsStateWithLifecycle()
    val resumeTick = rememberResumeTick()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    // Load the group's latest positions right away instead of waiting for the next 15 s poll.
    LaunchedEffect(Unit) { Sync.poll(ctx) }

    var sharing by remember { mutableStateOf(prefs.sharing) }
    LaunchedEffect(status.running, resumeTick) { sharing = prefs.sharing }

    // Coming back to the app: if sharing should be on but Android stopped it, restart it.
    LaunchedEffect(resumeTick) {
        if (resumeTick == 0) return@LaunchedEffect
        if (prefs.sharing && !Perms.hasLocation(ctx)) {
            prefs.sharing = false
            sharing = false
        } else if (prefs.sharing && !BeaconState.status.value.running) {
            Sharing.start(ctx)
        }
    }

    val setup = remember(resumeTick, sharing) { SetupState.read(ctx) }
    var showBgDialog by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<Member?>(null) }
    var focus by remember { mutableStateOf<FocusTarget?>(null) }
    var fitTick by remember { mutableIntStateOf(0) }

    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun afterStart() {
        sharing = true
        if (!Perms.hasBackground(ctx) && !prefs.bgPrompted) {
            prefs.bgPrompted = true
            showBgDialog = true
        }
    }

    val startLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Perms.hasLocation(ctx)) {
            Sharing.start(ctx)
            afterStart()
        } else {
            toast(ctx, "Beacon needs location access to share. You can allow it in Settings › Apps › Beacon.")
        }
    }

    fun turnOn() {
        if (Perms.hasLocation(ctx) && Perms.hasNotifications(ctx)) {
            Sharing.start(ctx)
            afterStart()
        } else {
            startLauncher.launch(Perms.startupPermissions())
        }
    }

    val members = remember(membersMap) {
        membersMap.values.sortedWith(compareBy<Member>({ it.id != selfId }, { it.name.lowercase() }))
    }
    val me = membersMap[selfId]
    val others = members.count { it.id != selfId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Beacon") },
                actions = {
                    IconButton(onClick = { shareInvite(ctx) }) {
                        Icon(Icons.Filled.Share, contentDescription = "Invite someone")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1.1f),
            ) {
                MemberMap(
                    members = members,
                    selfId = selfId,
                    focus = focus,
                    fitTick = fitTick,
                    modifier = Modifier.fillMaxSize(),
                )
                if (members.size > 1) {
                    FilledTonalButton(
                        onClick = { fitTick++ },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                    ) { Text("Show all") }
                }
            }

            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
            ) {
                item {
                    ShareCard(
                        sharing = sharing,
                        status = status,
                        intervalSec = prefs.intervalSec,
                        now = now,
                        onToggle = { on ->
                            if (on) {
                                turnOn()
                            } else {
                                Sharing.stop(ctx)
                                sharing = false
                            }
                        },
                    )
                }
                if (sharing && setup.needsAttention) {
                    item { SetupCard(setup) }
                }
                val err = syncError
                if (err != null) {
                    item {
                        Text(
                            "Can't load updates: $err",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }
                item {
                    Text(
                        "People",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                    )
                }
                if (others == 0) {
                    item { EmptyGroupCard(onInvite = { shareInvite(ctx) }) }
                }
                items(members, key = { it.id }) { m ->
                    val isSelf = m.id == selfId
                    MemberRow(
                        m = m,
                        isSelf = isSelf,
                        me = me,
                        now = now,
                        onClick = { focus = FocusTarget(m.lat, m.lon) },
                        onLongClick = { if (!isSelf) removeTarget = m },
                        onDirections = { openDirections(ctx, m) },
                    )
                }
            }
        }
    }

    if (showBgDialog) {
        AlertDialog(
            onDismissRequest = { showBgDialog = false },
            title = { Text("Keep sharing in the background") },
            text = {
                Text(
                    "Sharing is on. So it can restart by itself after your phone reboots, " +
                        "choose \"Allow all the time\" on the next screen.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBgDialog = false
                    bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showBgDialog = false }) { Text("Not now") }
            },
        )
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove ${target.name}?") },
            text = { Text("They'll disappear from your map until they send a new location.") },
            confirmButton = {
                TextButton(onClick = {
                    BeaconState.remove(ctx, target.id)
                    removeTarget = null
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text("Cancel") }
            },
        )
    }

    // An invite for a different group was shared into the app.
    val pendingText = pending
    if (pendingText != null) {
        val invite = remember(pendingText) { Group.parse(pendingText) }
        if (invite == null || invite.secret == prefs.groupSecret) {
            LaunchedEffect(pendingText) { BeaconState.pendingInvite.value = null }
        } else {
            AlertDialog(
                onDismissRequest = { BeaconState.pendingInvite.value = null },
                title = { Text("Switch groups?") },
                text = { Text("This invite is for a different group. Joining it means leaving your current one.") },
                confirmButton = {
                    TextButton(onClick = {
                        Sharing.joinGroup(ctx, invite.secret, invite.server ?: Prefs.DEFAULT_SERVER, invite.token)
                        BeaconState.pendingInvite.value = null
                        fitTick++
                    }) { Text("Join") }
                },
                dismissButton = {
                    TextButton(onClick = { BeaconState.pendingInvite.value = null }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun ShareCard(
    sharing: Boolean,
    status: ShareStatus,
    intervalSec: Int,
    now: Long,
    onToggle: (Boolean) -> Unit,
) {
    val every = "Every ${Format.interval(intervalSec)}"
    val sub = when {
        !sharing -> "Off. Your group can't see where you are."
        status.lastError != null -> "Couldn't send: ${status.lastError}. Retrying."
        status.lastSentAt > 0 -> "$every · last sent ${Format.ago(status.lastSentAt, now)}"
        else -> "$every · getting your location…"
    }
    ElevatedCard(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Share my location", style = MaterialTheme.typography.titleMedium)
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (sharing && status.lastError != null) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = sharing, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun SetupCard(setup: SetupState) {
    val ctx = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "Keep sharing from stopping",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            if (!setup.background) CheckRow("Location: Allow all the time", false) { Fixes.background(ctx) }
            if (!setup.precise) CheckRow("Precise location", false) { Fixes.precise(ctx) }
            if (!setup.battery) CheckRow("Battery: unrestricted", false) { Fixes.battery(ctx) }
            if (!setup.notifications) CheckRow("Notifications", false) { Fixes.notifications(ctx) }
        }
    }
}

@Composable
private fun EmptyGroupCard(onInvite: () -> Unit) {
    OutlinedCard(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("No one else here yet", style = MaterialTheme.typography.titleSmall)
            Text(
                "Send your invite code. Once someone joins and turns on sharing, they'll show up on the map.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onInvite) { Text("Invite someone") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MemberRow(
    m: Member,
    isSelf: Boolean,
    me: Member?,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDirections: () -> Unit,
) {
    val faded = !m.active || Format.isStale(m, now)
    val avatarColor = if (faded) Color.Gray else Color(Format.color(m.id, isSelf))
    val details = mutableListOf<String>()
    details.add(if (m.active) "Updated ${Format.ago(m.time, now)}" else "Stopped sharing ${Format.ago(m.time, now)}")
    if (m.battery in 0..100) details.add("${m.battery}%" + if (m.charging) " charging" else " battery")
    if (m.active && m.speed > 2f) details.add(Format.speed(m.speed))
    if (!isSelf && me != null) details.add("${Format.distance(Format.between(me, m))} away")

    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(avatarColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(Format.initials(m.name), color = Color.White, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (isSelf) "${m.name} (you)" else m.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (faded) MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!isSelf) {
            TextButton(onClick = onDirections) { Text("Directions") }
        }
    }
}
