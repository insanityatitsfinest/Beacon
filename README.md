# Beacon

Private, end-to-end encrypted location sharing for Android that keeps working in the background.

- Everyone installs Beacon and joins the same group with an invite code.
- Each phone posts its location (encrypted with AES-256-GCM) to an [ntfy](https://ntfy.sh) relay. The relay only sees scrambled data.
- The app shows everyone on an OpenStreetMap map with when they were last seen, battery level, speed and distance.
- Sharing runs as a foreground service with a persistent notification, restarts after reboots and app updates, and a 15-minute watchdog brings it back if Android kills it.

## Install

1. Open the **Releases** page of this repo on your phone and download the newest `Beacon-1.N.apk`.
2. Open it and allow installing from your browser if Android asks.
3. New builds install over old ones, so your group and settings are kept. The release key is private and kept in the repo's Actions secrets.

## Set up a group

1. Open Beacon, enter your name, tap **Start a new group**.
2. Tap the share icon and send the invite text to someone.
3. They install Beacon, enter their name, paste the invite (or share the text from Messages straight into Beacon), and tap **Join group**.
4. Each person turns on **Share my location**.

## Make background sharing reliable

When you turn sharing on, Beacon walks you through this, and **Settings › Background sharing** shows what's still missing:

- **Location: Allow all the time**. Lets sharing restart by itself after a reboot.
- **Battery: unrestricted**. Stops Android from pausing Beacon in Doze.
- **Notifications**. Needed for the sharing notification and "paused" alerts.
- **Samsung**: Settings › Battery › Background usage limits › **Never sleeping apps** › add Beacon.

## How it works

| Piece | File |
|---|---|
| Group secret → relay topic + AES key, invite codes | `Group.kt` |
| Foreground location service (Fused Location Provider) | `LocationService.kt` |
| Restart after reboot / update, watchdog | `BootReceiver.kt`, `Sharing.kt` |
| ntfy publish / poll | `Relay.kt`, `Sync.kt` |
| Map + people list | `ui/MainScreen.kt`, `ui/MemberMap.kt` |

Messages are cached on ntfy.sh for 12 hours, so opening the app shows everyone's last position from that window; Beacon also keeps the last known position of each person on the phone.

### Your own relay

- **Cloudflare Worker (recommended):** `relay/` is an always-on, ntfy-compatible relay for the Workers Free plan. See [relay/README.md](relay/README.md).
- **ntfy server:** run your own [ntfy server](https://docs.ntfy.sh/install/) on an always-on machine.

Either way, set it in **Settings › Relay server** with its access token. Invite codes created after that include the server and token, so new members join the right place with one paste.

## Build

GitHub Actions builds every push and publishes a numbered release (`v1.N`, where N is the build number plus 20). The APK (or the build log if it failed) is also pushed to the `apk` branch. Locally: `./gradlew assembleDebug`.
