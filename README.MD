# Notification Sync

Notification Sync is a Pebble companion app and watch app for syncing Android notifications to Pebble watches.

This fork keeps the notification delivery and action engine from Pebble Notification Center 2, while reshaping the watch experience around a PebbleOS-style notification list, notification detail view, and action menu. See [Supported watches](#supported-watches) for which watches it runs on.

## What it does

Notification Sync mirrors your Android phone's notifications to your Pebble. The phone stays in charge: what you see on the watch is what's in the phone's notification shade. Dismiss a notification on the phone and it leaves the watch; dismiss it on the watch and it leaves the phone (or use Dismiss from watch to clear it from the watch only).

- **Pop-ups**: a new notification buzzes and opens on the watch, with your choice of vibration, auto-close and when it may interrupt you. [More](docs/guide.md#alerts)
- **The list**: open the app on the watch to see everything on your phone, split into sections like the phone's shade (Conversations, Notifications, Silent) and with each busy app folded into a stack. [More](docs/guide.md#on-the-watch)
- **Actions**: dismiss, dismiss from the watch only, reply (quick replies or voice), snooze, show images, mute an app or chat, open on phone, run Tasker tasks. Choose which actions show and in what order. [More](docs/guide.md#the-action-menu)
- **Rules**: show, mute or hide each app, each group of its notification types, or a single type. Add text filters and per-app options. [More](docs/guide.md#rules)
- **History**: see what happened to each notification and why, and make a rule from it. [More](docs/guide.md#history)

The full user guide is in [docs/guide.md](docs/guide.md).

## Install

Install both artifacts from the same release:

- Android app: `notification-sync-mobile.apk`
- Pebble watch app: `Notifications.pbw`

## Supported watches

The watch app is built for:

| Platform | Watch |
|---|---|
| Emery | Pebble Time 2 |
| Basalt | Pebble Time, Pebble Time Steel |
| Diorite | Pebble 2 |
| Flint | Pebble 2 Duo |
| Gabbro | Pebble Round 2 |

It has only been tested on real hardware on Emery (Pebble Time 2). The others are only built and tried in the emulator.

## First setup

1. Open Notification Sync on the phone and grant **Notification access** and **Pebble app access**. Nothing reaches the watch without both. **Show notifications** is optional but needed for test notifications.
2. Seeing "Restricted setting"? Android blocks this for apps installed from a file; the welcome screen walks you through allowing it.
3. Send a test from **Tools → Test notifications** and lock the phone.

Details: [Getting started](docs/guide.md#getting-started).

## Where things live

| Tab | What's there |
|---|---|
| [Settings](docs/guide.md#settings) | Defaults for all apps: [Alerts](docs/guide.md#alerts), [Look](docs/guide.md#look), [Organize](docs/guide.md#organize), [What's mirrored](docs/guide.md#whats-mirrored), [Actions](docs/guide.md#actions), [Advanced](docs/guide.md#advanced). |
| [Rules](docs/guide.md#rules) | Per-app show / mute / hide, notification types, filters, Advanced… per-app options. |
| [History](docs/guide.md#history) | Recent notifications, why each was shown, muted or hidden. |
| [Tools](docs/guide.md#tools) | Test notifications, Help (user guide, permissions, save logs), About. |

Two things that surprise people:

- Messages inside one chat notification are shown **newest first**, the reverse of the phone. Turn on **Settings → Look → Oldest message first** for the phone's order. [More](docs/guide.md#chat-message-order)
- **Hide ongoing** (Settings → What's mirrored) can hide apps that post normal notifications as "ongoing". Make an exception per app in Rules. [More](docs/guide.md#hide-ongoing)

## 2.0 Release

Notification Sync 2.0 is the first release of this fork's PebbleOS-style notification experience.

- Adds a stock-inspired watch notification list, detail screen, action menu, empty state, and notification launch flow.
- Keeps the live Android notification shade as the source of truth, including dismiss sync, replies, voice replies, snooze, mute, silence, open on phone, and image viewing actions where supported.
- Adds Android companion settings for interruption behavior, notification sorting/filtering, app and notification-channel control, unsupported emoji naming, and watchface-aware launch behavior.
- Uses platform-specific watch payload behavior so Emery-class watches can receive fuller detail/action payloads without forcing Basalt through the same memory budget.
- Preserves Basalt/Diorite support with a smaller detail cache and shorter action titles; every watch uses the same app-drawn action menu.
- Tightens detail loading so Emery notification details wait for complete body/action data instead of showing truncated preview text.

## Credits

Notification Sync is based on [Pebble Notification Center 2](https://github.com/matejdro/PebbleNotificationCenter2) by Matej Drobnič. The original project did the hard work of building a full Android-to-Pebble notification sync system with rich actions, rules, images, replies, snoozing, and offline notification history.

The PebbleOS-style notification UI direction and watch-side visual assets in this fork are derived from the open source [Core Devices PebbleOS](https://github.com/coredevices/pebbleos) project.

This fork is not an official Pebble, Core Devices, Rebble, or Pebble Notification Center release.

## What This Fork Changes

- Renames the app to Notification Sync.
- Reworks the watch app around a PebbleOS-style notification list, notification detail view, empty state, dismiss flow, and action menu.
- Keeps Notification Center actions such as dismiss, replies, voice replies, snooze, image display, mute, and open on phone.
- Modernizes the Android companion app UI around Material You-style settings and notification rules screens.
- Adds per-app, per-channel-group and per-notification-channel controls to show, mute or hide, plus text filters.
- Adds configurable notification interruption behavior so new notifications can either open immediately or wait while the user is interacting with the watch.
- Parses unsupported Pebble emoji into readable `:emoji_name:` labels.
- Adds a watchface-aware launch option for deferring Notification Sync launches until the watch is back on a watchface.
- Targets Android 16 for the companion app.
- Builds for Basalt, Diorite, Emery, Flint and Gabbro.
- Vendors the shared PebbleCommons code so the fork contains the watch-side sync fixes used by this branch.

## Project Layout

- `mobile/` - Android companion app.
- `watch/` - Pebble watch app.
- `PebbleCommons/` - Shared Pebble support code, vendored for this fork.
- `protocol.md` - Phone/watch protocol notes.
- `plan.md` - Current project plan and implementation notes.

## Building

### Android App

Needs JDK 21 (newer JDKs, such as 26, fail the build) and `ANDROID_HOME` pointing at your Android SDK.

Open the `mobile/` directory in Android Studio or build from the command line with Gradle:

```sh
cd mobile
./gradlew assembleDebug
```

### Watch App

Build the Pebble watch app from the `watch/` directory with Pebble SDK 4.44, the version CI uses:

```sh
uv tool install --python 3.13 pebble-tool
pebble sdk install 4.44
cd watch
pebble build
```

The watch package is configured as `Notification Sync` and the generated PBW is named `Notifications.pbw`.

The watch tests in `watch/tests/` are plain C programs built with your computer's compiler; the *Watch synchronization regression tests* step in [.github/workflows/test-build.yaml](.github/workflows/test-build.yaml) shows how CI builds and runs them.

## Release Artifacts

The 2.0 release ships two installable artifacts:

- Android companion APK: `notification-sync-mobile.apk`
- Pebble watch app: `Notifications.pbw`

Install both artifacts for the matching phone/watch protocol.

## License

This project follows the license of the original Pebble Notification Center 2 project. See [LICENSE](LICENSE).
