# Paperclip

An open source Android app for archiving personal content — links, photos, videos, audio, notes, checklists, drawings and PDFs — that keeps everything on your devices. No account, no cloud, no third-party servers.

> The app's interface is in Italian.

## Features

- **Archive anything**: links (with an offline reader copy), photos and videos from the in-app camera, audio recordings, notes with light Markdown, checklists, drawings, PDFs and document scans.
- **Organize**: nested folders, tags, pinning, "to read" state, trash, automatic rules, and *Riscopri*, which brings old items back to the top of the feed.
- **Read and search**: offline reader with highlights and notes, read aloud, full-text search over articles, PDFs, OCR of photos and on-device audio transcription.
- **Privacy**: PIN/biometric lock, private items revealed by the device's screen lock, encrypted backups (AES-GCM).
- **Peer-to-peer sync** between your own paired devices over the local network, or over Bluetooth / Wi-Fi Direct when there is no shared Wi-Fi; with the Windows app also over plain Bluetooth when phone and PC are on different networks. Requests are signed; no server involved.
- **Sharing**: `.paperclip` packages, self-contained HTML pages, and shared folders with other people over Wi-Fi.
- **Import / export**: browser bookmarks, Pocket, Google Keep Takeout; Markdown (Obsidian-style), bookmarks HTML, Readwise CSV.
- **Home screen widgets**, launcher shortcuts and a Quick Settings tile.
- **Wear OS companion** (`:wear`): feed, quick notes, voice recordings, tiles and complications, talking to the phone over the Wear Data Layer.
- **Reminders**, set while creating an item or from its detail: the notification shows title and description, unless the archive lock is on.
- RSS/Atom feeds, broken-link detection.
- A **guide** at first start (again from **Impostazioni → Guida all'app**), the news of each update at its first start, and the whole changelog in **Impostazioni → Novità**.

## Download

From [the latest release](https://github.com/francescomarcari24-creator/Paperclip/releases/latest):

- **Android**: `Paperclip-<version>.apk`. Open it on your phone (allow installing from unknown sources when asked). Requires Android 8.0 or later.
- **Windows**: `Paperclip-<version>-windows-x64.msi` for most PCs, `-windows-arm64.msi` for ARM PCs (Snapdragon). The Windows app syncs with the phone as one more paired device, over the local network or Bluetooth. Its source is on the [`desktop`](https://github.com/francescomarcari24-creator/Paperclip/tree/desktop/desktop) branch.

To update, install the new version over the old one: your archive is kept. **Exception:** since 1.3.0 the APK is signed with Paperclip's release key, so an Android install of 1.1.0 or 1.2.0 can't be updated in place: make a backup (**Impostazioni → Backup**), uninstall, install the new version and restore the backup, once. Both apps check for updates once a day and from **Impostazioni → Aggiornamenti**: they only ask GitHub for the number of the latest release, nothing about you is sent and nothing is installed automatically.

Paperclip has no account, no ads and no analytics, and never sends your archive to the developer or to third parties (details in **Impostazioni → Informazioni**).

## Building

Requirements: Android Studio (recent), JDK 21, Android SDK 37.

```sh
git clone https://github.com/francescomarcari24-creator/Paperclip.git
cd Paperclip
./gradlew :app:assembleDebug      # phone app
./gradlew :wear:assembleDebug     # Wear OS app
```

Builds are signed with your machine's standard debug key. To have builds from several machines install over each other without losing data, place the same `debug.keystore` at `app/debug.keystore` on each one: it is picked up automatically and is git-ignored. **Never commit a keystore.**

The APKs on GitHub come from the `publish` build type (`./gradlew :app:assemblePublish`), signed with the release key described by a git-ignored `keystore.properties` at the project root (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); without that file only the other build types can be signed. The Windows app is a separate Gradle build on the `desktop` branch (`cd desktop && ./gradlew run`, `packageMsi`).

## Project structure

| Path | Contents |
| --- | --- |
| `app/` | Phone app (Kotlin, Jetpack Compose, Room, WorkManager, Glance widgets) |
| `wear/` | Wear OS companion app |
| `desktop/` (branch `desktop`) | Windows app (Compose Multiplatform) |
| `CLAUDE.md` | Detailed architecture notes |
| `CHANGELOG.md` | What changed in each release |

## License

[MIT](LICENSE)
