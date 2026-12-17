package com.beaconshare.app.ui

import android.content.Context
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beaconshare.app.BeaconState
import com.beaconshare.app.Group
import com.beaconshare.app.Prefs
import com.beaconshare.app.Sharing

/**
 * Handles an invite shared or pasted into the app while you're already in a group:
 * - a different group: offer to switch groups
 * - your group on a different relay (or with a new token): offer to switch relay
 */
@Composable
fun PendingInviteDialog() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val pending by BeaconState.pendingInvite.collectAsStateWithLifecycle()
    val text = pending
    if (text != null) InviteDecision(ctx, prefs, text)
}

@Composable
private fun InviteDecision(ctx: Context, prefs: Prefs, text: String) {
    val invite = remember(text) { Group.parse(text) }
    val dismiss: () -> Unit = { BeaconState.pendingInvite.value = null }

    if (invite == null) {
        LaunchedEffect(text) {
            toast(ctx, "No Beacon invite code found")
            dismiss()
        }
    } else {
        val server = (invite.server ?: Prefs.DEFAULT_SERVER).trim().trimEnd('/')
        val sameGroup = invite.secret == prefs.groupSecret
        val relayChanged = server != prefs.server || (invite.token != null && invite.token != prefs.token)
        val host = Uri.parse(server).host ?: server

        if (sameGroup && !relayChanged) {
            LaunchedEffect(text) {
                toast(ctx, "You're already in this group")
                dismiss()
            }
        } else if (sameGroup) {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text("Switch relay server?") },
                text = {
                    Text(
                        "This invite is for your current group, but it uses a different relay:\n\n$host\n\n" +
                            "Everyone in the group needs to be on the same relay to see each other.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        Sharing.updateServer(ctx, server, invite.token)
                        dismiss()
                        toast(ctx, "Relay switched to $host")
                    }) { Text("Switch") }
                },
                dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
            )
        } else {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text("Switch groups?") },
                text = { Text("This invite is for a different group. Joining it means leaving your current one.") },
                confirmButton = {
                    TextButton(onClick = {
                        Sharing.joinGroup(ctx, invite.secret, server, invite.token)
                        dismiss()
                    }) { Text("Join") }
                },
                dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
            )
        }
    }
}
