# Paperclip

An open source Android app for archiving personal content — links, photos, videos, audio, notes, checklists, drawings and PDFs — that keeps everything on your devices. No account, no cloud, no third-party servers.

> The app's interface is in Italian.

## Features

- **Archive anything**: links (with an offline reader copy), photos and videos from the in-app camera, audio recordings, notes with light Markdown, checklists, drawings, PDFs and document scans.
- **Organize**: nested folders, tags, pinning, "to read" state, trash, automatic rules, and *Riscopri*, which brings old items back to the top of the feed.
- **Read and search**: offline reader with highlights and notes, read aloud, full-text search over articles, PDFs, OCR of photos and on-device audio transcription.
- **Privacy**: PIN/biometric lock, private items revealed by the device's screen lock, encrypted backups (AES-GCM).
- **Peer-to-peer sync** between your own paired devices over the local network, or over Bluetooth / Wi-Fi Direct when there is no shared Wi-Fi. Requests are signed; no server involved.
- **Sharing**: `.paperclip` packages, self-contained HTML pages, and shared folders with other people over Wi-Fi.
- **Import / export**: browser bookmarks, Pocket, Google Keep Takeout; Markdown (Obsidian-style), bookmarks HTML, Readwise CSV.
- **Home screen widgets**, launcher shortcuts and a Quick Settings tile.
- **Wear OS companion** (`:wear`): feed, quick notes, voice recordings, tiles and complications, talking to the phone over the Wear Data Layer.
- RSS/Atom feeds, reminders, broken-link detection.

## Download

Get the latest APK from [Releases](https://github.com/francescomarcari24-creator/Paperclip/releases/latest) and open it on your phone (allow installing from unknown sources when asked). To update, install the new APK over the old one: your archive is kept.

The app can check for new versions itself: **Impostazioni → Aggiornamenti → Verifica aggiornamenti**. It only asks GitHub for the latest release, nothing is sent and nothing is installed automatically.

Requires Android 8.0 or later; the Wear OS companion requires Wear OS 3 or later.

## Building

Requirements: Android Studio (recent), JDK 21, Android SDK 37.

```sh
git clone https://github.com/francescomarcari24-creator/Paperclip.git
cd Paperclip
./gradlew :app:assembleDebug      # phone app
./gradlew :wear:assembleDebug     # Wear OS app
```

Builds are signed with your machine's standard debug key. To have builds from several machines install over each other without losing data, place the same `debug.keystore` at `app/debug.keystore` on each one: it is picked up automatically and is git-ignored. **Never commit a keystore.**

## Project structure

| Path | Contents |
| --- | --- |
| `app/` | Phone app (Kotlin, Jetpack Compose, Room, WorkManager, Glance widgets) |
| `wear/` | Wear OS companion app |
| `CLAUDE.md` | Detailed architecture notes |
| `CHANGELOG.md` | What changed in each release |

## License

[MIT](LICENSE)
