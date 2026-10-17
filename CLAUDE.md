# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

Paperclip is a single-module (`:app`) Android app for archiving personal content: links, photos, videos, audio recordings, notes, and checklists.

**Theme switches cross-fade** (`ui/theme/Theme.kt` animates every color for 450 ms). Activities declare `configChanges="uiMode"` so that a system light/dark switch reaches Compose instead of recreating the activity. Screens use `ui/components/AppTopBar` instead of Material's `TopAppBar`: the latter animates its container color on its own spring and drifts out of step with the fade. The status bar icons flip when the animated surface crosses mid-brightness. The app color (`AccentColor` in `UiPreferences`, chosen in Settings) is either `SYSTEM` (Material You on Android 12+, built-in defaults before) or a fixed seed color. For a seed, `Theme.kt` generates the whole scheme with material-color-utilities (`SchemeFidelity`). Use `MaterialTheme.colorScheme` roles, never hardcoded colors, so UI follows both.

**User-facing strings are Italian and hardcoded** in Kotlin (toasts, labels, status messages) rather than in `strings.xml`. New UI text should match.

## Signing

All build types (debug, release, perf) are signed with the shared debug key `app/debug.keystore`, which is committed to the repo (it's private) and configured in `app/build.gradle.kts` (`signingConfigs.debug`, default `android`/`androiddebugkey` credentials). This lets builds from any dev machine install over the app on the device without uninstalling it, which would wipe the user's archive. Don't switch back to the per-machine `~/.android/debug.keystore`. A separate release keystore is needed before any Play Store upload or before making the repo public.

## Architecture

**No DI framework. Manual wiring happens in `ui/MainActivity.kt`.** `onCreate` builds every singleton-like dependency: `PaperclipDatabase`, `ArchiveRepository`, `FileStorageManager`, the audio managers, `SecurityPreferences`/`SecurityManager`, `BackupManager`, `P2PSyncManager`, and `ReminderScheduler`. It passes them into the `MainViewModel`/`AddEditViewModel` factories and into `PaperclipAppNav`. A new dependency needs to be created there and threaded through the navigation graph. `ui/share/ShareReceiverActivity.kt` is a second entry point (the `ACTION_SEND` target for text, image, video, and audio). It builds its own DB and repository instances separately.

**Data layer** (`data/`):
- Room DB `paperclip_database` holds the entities `ArchiveItem`, `Folder`, `Tag`, and `ItemTagCrossRef` (many-to-many between items and tags). `ArchiveItemWithDetails` is the relation used in most queries.
- The DB is at `version = 3` with `exportSchema = false`. Migrations live in `PaperclipDatabase` (`MIGRATION_1_2` adds `highlightsJson` for PDF highlights, `MIGRATION_2_3` adds the reminder columns). `fallbackToDestructiveMigration(dropAllTables = true)` is still the fallback, so a schema change wipes user data unless a matching migration is added.
- `ArchiveItem` is one polymorphic table keyed by `ItemType`. `contentUrl` holds a URL for LINK items and an absolute local file path for media items. Checklists are stored as JSON in `checklistJson` (Gson, via `Converters`).
- `ArchiveRepository.saveItemWithTags` upserts the item and rewrites its tag cross-refs in one transaction. Use it instead of DAO calls when tags are involved.

**Media storage:** all captured or imported media is copied into private storage at `filesDir/media/` (`util/FileStorageManager.kt`). Use `FileStorageManager.mediaDir(context)` and `resolveMediaFile(context, path)` rather than building paths by hand: stored absolute paths differ across devices, so lookups fall back to the file name inside `media/`. Exposure to other apps goes through the `FileProvider` (`${applicationId}.fileprovider`, `res/xml/file_paths.xml`). Capture happens in-app through CameraX (`ui/camera/`) and `AudioRecorderManager`, not through external camera intents.

**Backup** (`util/BackupManager.kt`): on import, `contentUrl` paths that contain `/media/` are rewritten to the local media dir, because absolute paths differ across devices.

**P2P sync** (`util/P2PSyncManager.kt`, `ui/sync/P2PSyncScreen.kt`): local-network sync with no server. Each device opens a `ServerSocket` on a random port and advertises/discovers `_paperclip-sync._tcp` over NSD. Sync is bidirectional: pull the remote payload, merge it (`mergePayload`), then push the local payload. The payload carries only DB rows; missing media files are downloaded via `GET /media/<name>`. Merge rules: items match on `(title, createdAt)` and the newer `updatedAt` wins; folders and tags match by name and their ids are remapped. This is why editing an item must preserve `createdAt` (`AddEditViewModel` keeps the loaded `originalItem`). The app targets SDK 37, so on Android 17+ all LAN traffic (NSD, sockets) needs the runtime permission `ACCESS_LOCAL_NETWORK` ("Nearby devices"). `P2PSyncScreen` requests it and starts P2P only once it's granted. A missing grant doesn't throw: connections just time out. Discovery depends on a few details: a `WifiManager.MulticastLock` is held while P2P runs, because many Wi-Fi drivers (seen on Android 12) drop incoming mDNS otherwise, so the device is seen but never sees others. Services are resolved one at a time, since before Android 14 concurrent resolves fail with `FAILURE_ALREADY_ACTIVE`. The device id is stable, kept in `noBackupFilesDir`.

**Reminders** (`reminder/`, bell in `ItemDetailScreen`): an item's reminder lives on the item itself, as `reminderMinutes` (time of day, null when no reminder is set) and `reminderDays` (weekday bitmask, Monday = bit 0; 0 means it fires once). Because it's stored on the item, it travels with backups and P2P sync. `ReminderScheduler` keeps one `AlarmManager` alarm per item, for the next occurrence only. When the alarm fires, `ReminderReceiver` shows the notification, then schedules the next occurrence or clears a one-off reminder. Alarms are lost on reboot and on app update and don't arrive with synced data. So `ReminderRescheduleReceiver` (boot, package replaced, time change) and `MainActivity.onStart` call `rescheduleAll`. Without the exact-alarm permission it falls back to a 10-minute window. Tapping the notification opens `MainActivity` with `EXTRA_OPEN_ITEM_ID`, and `PaperclipAppNav` navigates to the detail screen once past the lock screen.

**Security** (`security/`): `MainActivity` extends `FragmentActivity` because `BiometricPrompt` requires it.