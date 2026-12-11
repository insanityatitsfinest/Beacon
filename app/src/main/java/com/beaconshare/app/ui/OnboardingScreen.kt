package com.beaconshare.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.beaconshare.app.BeaconState
import com.beaconshare.app.Group
import com.beaconshare.app.Prefs
import com.beaconshare.app.Sharing

@Composable
fun OnboardingScreen(onJoined: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val clipboard = LocalClipboardManager.current
    val pending by BeaconState.pendingInvite.collectAsStateWithLifecycle()

    var name by rememberSaveable { mutableStateOf(prefs.name) }
    var code by rememberSaveable { mutableStateOf("") }
    val invite = remember(code) { Group.parse(code) }

    // Invite text shared into Beacon from another app
    LaunchedEffect(pending) {
        val text = pending ?: return@LaunchedEffect
        if (Group.parse(text) != null) code = text
        BeaconState.pendingInvite.value = null
    }

    Scaffold { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text("Beacon", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Text(
                "Share your live location with the people you choose. It's encrypted on your phone before it's sent.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text("Your name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    prefs.name = name
                    // Keeps your own server/token if you'd set one up before leaving a group.
                    Sharing.joinGroup(ctx, Group.newSecret(), prefs.server, prefs.token)
                    onJoined()
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Start a new group") }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text("Got an invite?", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                label = { Text("Invite code") },
                placeholder = { Text("BCN1.…") },
                isError = code.isNotBlank() && invite == null,
                supportingText = if (code.isNotBlank() && invite == null) {
                    { Text("That doesn't look like a Beacon invite code") }
                } else {
                    null
                },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clipboard.getText()?.text?.let { code = it } }) {
                    Text("Paste")
                }
                Button(
                    onClick = {
                        val inv = invite ?: return@Button
                        prefs.name = name
                        Sharing.joinGroup(ctx, inv.secret, inv.server ?: Prefs.DEFAULT_SERVER, inv.token)
                        onJoined()
                    },
                    enabled = name.isNotBlank() && invite != null,
                ) { Text("Join group") }
            }
        }
    }
}
