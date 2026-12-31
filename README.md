# GoblinReader

**Your books. Your pace. Your reading sanctuary.**

GoblinReader is a privacy-first Android reader for DRM-free EPUB books and CBZ/CBR comics. Bring your own library, customize the reading experience, and keep your notes and progress under your control. Built for phones and tablets, including offline use.

[![Download Android beta](https://img.shields.io/badge/Download_Android_beta-0.1.0--beta.13-2e7356?style=for-the-badge)](https://github.com/RobinV87/GoblinReader/releases/download/v0.1.0-beta.13/GoblinReader.apk)

[Download beta APK](https://github.com/RobinV87/GoblinReader/releases/download/v0.1.0-beta.13/GoblinReader.apk) · [Release notes and all beta.13 assets](https://github.com/RobinV87/GoblinReader/releases/tag/v0.1.0-beta.13) · [All releases](https://github.com/RobinV87/GoblinReader/releases)

**Android 8.0+ · Beta software · No account required for local reading**

The published beta linked above is 0.1.0-beta.13 (build 78). There is not yet a stable 1.0 release. Newer pre-releases appear on **All releases**; GitHub's "latest" stable-release link does not include prereleases. Beta software can contain bugs.

## Make reading yours

| | What you can do |
| --- | --- |
| **Reading Sanctuary** | Make reading the focus with an optional book-first home, configurable typography, margins, themes, focus mode and Midnight Mode. Resume with the One Tap home-screen widget. |
| **Your library** | Import your DRM-free EPUBs and CBZ/CBR comics, organize and browse your own collection, and optionally connect to SMB or Kavita libraries. |
| **Living Codex & Lexicon** | Keep highlights, notes, bookmarks, character and world entries in a personal wiki, with spoiler-aware source passages. Lookup words using the optional offline dictionary and on-device translation. |
| **GoblinSpark & GoblinSense** | Discover possible next reads by mood, optionally using your BookGoblin catalogue. Enable local habit learning, reading-pace estimates and approved adaptive appearance if you want them. |
| **Comic Engine** | A dedicated comic-reading experience with streaming page loading, zoom and fit modes, shelf and series navigation, and guided panel features. |
| **Protect the hoard** | Export portable metadata or full-library ZIP backups. Engine-enabled builds offer optional metadata backups to a local folder, NAS, Google Drive or a compatible self-hosted vault. |

GoblinSense learning is opt-in and device-local. Reading is usable without BookGoblin or an online account.

## Install or update

1. Download `GoblinReader.apk` from the linked [beta release](https://github.com/RobinV87/GoblinReader/releases/tag/v0.1.0-beta.13), or choose a newer published beta from [all releases](https://github.com/RobinV87/GoblinReader/releases). Do not choose a source-code ZIP.
2. On Android, open the downloaded APK and review the install prompt. Android may ask permission for your browser or file manager to install apps. Permit it only for this trusted source; you can turn it off afterwards.
3. Launch GoblinReader and import books from your own files.
4. Existing users: export a backup before updating, and install the new signed APK **over** the existing installation. Do not uninstall or clear app data. If Android refuses an update, stop and investigate rather than removing the old app.

The release also contains a ZIP and an APK SHA-256 checksum for integrity verification. The in-app updater verifies download integrity, package identity and signing certificate. Older alpha builds may not discover beta prereleases reliably; use the manual APK upgrade above.

## Privacy and ownership

- No ads, mandatory accounts or tracking in local reading.
- Local reading works offline; optional server connections, online downloads and backups are user-controlled.
- Your publication files and reading data are yours. Portable ZIP export is available, even without GoblinEngine integration.
- Optional automated GoblinSync archives contain reading metadata, not copies of your whole ebook library. Keep an independent copy of the original publication files as well.
- Use only publications you are entitled to read. DRM-protected books are not supported.

## The Goblin ecosystem

| Project | Role |
| --- | --- |
| **GoblinReader** | Read and explore your books and comics. |
| [BookGoblin](https://github.com/RobinV87/BookGoblin) | Catalogue your collection, reading history and wishlist. |
| [GoblinEngine](https://github.com/RobinV87/GoblinEngine) | Shared infrastructure for local-first data, backups and app integration. |

## Feedback and development

GoblinReader is publicly developed and currently in beta. If you find a problem, [open an issue](https://github.com/RobinV87/GoblinReader/issues) with your Android version, app version and steps to reproduce it. Please leave private book excerpts, personal library data and credentials out of reports.

The Android app is built with Kotlin, Jetpack Compose and Readium for EPUB rendering. See [beta acceptance and known release gates](BETA_ACCEPTANCE.md), [GoblinSense](docs/GOBLINSENSE.md), [Comic Reader](COMIC_READER.md), [backup and recovery](GOBLINSYNC.md) and [data integrity](DATA_INTEGRITY.md) for technical details. Physical-device acceptance and independent backups remain important during beta.

If you enjoy the app, an optional support link is available in the app. Donations are voluntary and never unlock features.
