# Hermex for Android

A standalone Android shell for [Hermes WebUI](https://github.com/nesquena/hermes-webui) —
chat with your self-hosted [Hermes Agent](https://github.com/NousResearch/hermes-agent)
from any Android phone.

## Relationship to Hermex (read this first)

This project is **not a code port** of the iOS [Hermex](https://github.com/uzairansaruzi/hermex)
app. Hermex is a native SwiftUI client with its own API layer; none of its source is
used here — there is nothing to port across from Swift to Kotlin.

Instead, this is an **independent Android wrapper** that delivers the same user
experience: it embeds the mobile web UI of [hermes-webui](https://github.com/nesquena/hermes-webui)
— the same backend Hermex talks to — in a native WebView shell. Because both apps are
clients of the same backend, the screens and features are effectively 1:1, but the
implementation is entirely this project's own.

- Upstream backend: **hermes-webui** (MIT) — this wraps its web UI, it does not modify it
- Name inspiration: **Hermex** (MIT) — the iOS client this is the Android equivalent of
- Not affiliated with either project; both are credited below.

## Features

- **Full Hermes WebUI** — chat, sessions, files, kanban, cron: everything the backend serves
- **Persistent login** — cookies survive across launches, sign in once
- **Immersive full-screen** — the bottom navigation bar auto-hides (swipe up to peek)
- **Safe-area aware** — content never clips under the status/nav bars (Android 15/16 edge-to-edge handled)
- **Draggable settings gear** — auto-dims when idle, docks to the top/bottom edges, remembers its position
- **Native downloads** — files land in the Android Downloads folder via DownloadManager
- **Unreachable-server detection** — friendly retry screen instead of a silent black screen when the host is down
- **Configurable server URL** — default is your Tailscale/LAN address, editable in-app

## Requirements

- [hermes-webui](https://github.com/nesquena/hermes-webui) running and reachable from
  the phone (Tailscale, same LAN, or a tunnel — plain HTTP is fine)
- Android 10+ (minSdk 29)

## Build

```bash
# sdk.dir in local.properties must point at your Android SDK, e.g.:
#   sdk.dir=/Users/you/Library/Android/sdk
export JAVA_HOME=/path/to/jdk17   # Android Studio's bundled JBR works
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Install

**Easiest — grab the latest release (no build needed):**

```bash
# 1. Download the APK
curl -LO https://github.com/melxusgid/hermex-android/releases/latest/download/hermex-android.apk

# 2. Install it (phone connected with USB debugging enabled)
adb install -r hermex-android.apk
```

Or grab `hermex-android.apk` from the [Releases page](https://github.com/melxusgid/hermex-android/releases)
and sideload it (allow "install unknown apps").

First launch: tap the gear → set your server URL (`http://<host>:8787`), then sign in
with your WebUI password.

**From source:**

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Notes

- Debug-signed APKs trigger a Play Protect "unknown app" warning — that's expected.
- The bottom nav bar is hidden for full-screen; swipe up from the bottom edge to
  reveal it (needed for the system Back button).
- The Mac/host must be awake and reachable — same constraint as the iOS app.

## Credits

This project builds on two MIT-licensed projects and is grateful to both:

- [hermes-webui](https://github.com/nesquena/hermes-webui) (MIT) — the backend this app wraps; all UI/content comes from it
- [Hermex](https://github.com/uzairansaruzi/hermex) (MIT) — the native iOS client by uzairansaruzi that inspired this project's name and purpose

No code from either project is included in this repository. This is an independent
implementation; if the Hermex developer ships an official Android app, prefer it.

## License

MIT — see [LICENSE](LICENSE).
