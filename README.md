# Hermex for Android

A standalone Android shell for [Hermes WebUI](https://github.com/nesquena/hermes-webui) —
chat with your self-hosted [Hermes Agent](https://github.com/NousResearch/hermes-agent)
from any Android phone.

The iOS [Hermex](https://github.com/uzairansaruzi/hermex) app is native SwiftUI; this
is the Android equivalent — a minimal Kotlin WebView wrapper around the same
mobile-friendly WebUI backend. Same screens, same features, running as an installable
APK.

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

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or copy the APK to the phone and sideload it (allow "install unknown apps").

First launch: tap the gear → set your server URL (`http://<host>:8787`), then sign in
with your WebUI password.

## Notes

- Debug-signed APKs trigger a Play Protect "unknown app" warning — that's expected.
- The bottom nav bar is hidden for full-screen; swipe up from the bottom edge to
  reveal it (needed for the system Back button).
- The Mac/host must be awake and reachable — same constraint as the iOS app.

## Credits

- [hermes-webui](https://github.com/nesquena/hermes-webui) (MIT) — the backend this wraps
- [Hermex](https://github.com/uzairansaruzi/hermex) (MIT) — iOS client that inspired the name

Not affiliated with either project.

## License

MIT — see [LICENSE](LICENSE).
