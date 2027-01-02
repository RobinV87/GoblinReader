# GoblinReader

![GoblinReader: an illustrated fantasy reading nook with a goblin reading beside a rainy window](docs/images/banner.jpg)

**Your books. Your pace. Your reading sanctuary.**

GoblinReader is a privacy-first Android reader for DRM-free EPUB books and CBZ/CBR comics. Bring your own library, customize the reading experience, and keep your notes and progress under your control. Built for phones and tablets, including offline use.

## Download for Android

**[Download beta APK](https://github.com/RobinV87/GoblinReader/releases/download/v0.1.0-beta.16/GoblinReader.apk)** · [Release notes and all beta.16 assets](https://github.com/RobinV87/GoblinReader/releases/tag/v0.1.0-beta.16) · [All releases](https://github.com/RobinV87/GoblinReader/releases)

**Android 8.0+ · Beta software · No account required for local reading**

The published beta linked above is 0.1.0-beta.16 (build 81). There is not yet a stable 1.0 release. Newer pre-releases appear on **All releases**; GitHub's "latest" stable-release link does not include prereleases. Beta software can contain bugs.

## GoblinHoard: beta.17 candidate

The next beta brings a dedicated Comic Den, local and Kavita reading orders,
recorded comic statistics, searchable reading history, edition comparison,
offline run downloads and portable run recovery. See the [candidate release notes](docs/releases/0.1.0-beta.17.md) for details and known limitations.

The download above remains the last verified published build until beta.17
is published. See [all releases](https://github.com/RobinV87/GoblinReader/releases)
for newly published APKs. The beta.17 screenshots have not yet been captured.

## Step inside the reading sanctuary

Real screenshots from the Android beta, cropped only to remove system bars and resized for documentation.

<table>
  <tr>
    <td align="center" width="33%"><a href="docs/images/sanctuary.jpg"><img src="docs/images/sanctuary.jpg" width="230" alt="Reading Sanctuary with the current book cover, progress and Continue reading button"></a></td>
    <td align="center" width="33%"><a href="docs/images/reading-den.jpg"><img src="docs/images/reading-den.jpg" width="230" alt="Reading Den with the current book, progress, story reminder and mood discovery"></a></td>
    <td align="center" width="33%"><a href="docs/images/library.jpg"><img src="docs/images/library.jpg" width="230" alt="Cover-first local library with reading progress, search and filters"></a></td>
  </tr>
  <tr>
    <td align="center"><strong>Reading Sanctuary</strong><br>One book, one button, fewer distractions.</td>
    <td align="center"><strong>The Reading Den</strong><br>Resume your story, refresh your memory or discover your next read.</td>
    <td align="center"><strong>Your own library</strong><br>Browse your collection and pick up where you left off.</td>
  </tr>
</table>

<details>
<summary>See the actual EPUB reading interface</summary>

<p align="center">
  <a href="docs/images/reader.jpg"><img src="docs/images/reader.jpg" width="300" alt="Dark reading page with serif typography, chapter progress and reading tools"></a>
</p>

<p align="center"><strong>Read your way</strong><br>Adjust typography, themes and reading controls for a comfortable experience.</p>

</details>

## Make reading yours

| | What you can do |
| --- | --- |
| **Reading Sanctuary** | Make reading the focus with an optional book-first home, configurable typography, margins, themes, focus mode and Midnight Mode. Resume with the One Tap home-screen widget. |
| **Your library** | Import your DRM-free EPUBs and CBZ/CBR comics, organize and browse your own collection, and optionally connect to SMB or Kavita libraries. Opt in to encrypted, device-local saved logins to reconnect without retyping credentials. |
| **Make it feel like home** | Preview and apply Night, Paper, Midnight, Slate or System appearance. App themes are independent of book page colors. Browse grouped settings and see available software updates without hunting for them. |
| **Living Codex & Lexicon** | Keep highlights, notes, bookmarks, character and world entries in a personal wiki, with spoiler-aware source passages. Lookup words using the optional offline dictionary and on-device translation. |
| **GoblinSpark & GoblinSense** | Discover possible next reads by mood, optionally using your BookGoblin catalogue and available shared covers. Recall story passages from before your saved reading position. Enable local habit learning, reading-pace estimates and approved adaptive appearance if you want them. |
| **Comic Engine** | A dedicated comic-reading experience with streaming page loading, zoom and fit modes, shelf and series navigation, and guided panel features. Beta.17 candidate adds the Comic Den, custom runs and recorded reading history. |
| **Protect the hoard** | Export portable metadata or full-library ZIP backups. Engine-enabled builds offer optional metadata backups to a local folder, NAS, Google Drive or a compatible self-hosted vault. |

GoblinSense learning is opt-in and device-local. Reading is usable without BookGoblin or an online account.

## Install or update

1. Download `GoblinReader.apk` from the linked [beta release](https://github.com/RobinV87/GoblinReader/releases/tag/v0.1.0-beta.16), or choose a newer published beta from [all releases](https://github.com/RobinV87/GoblinReader/releases). Do not choose a source-code ZIP.
2. On Android, open the downloaded APK and review the install prompt. Android may ask permission for your browser or file manager to install apps. Permit it only for this trusted source; you can turn it off afterwards.
3. Launch GoblinReader and import books from your own files.
4. Existing users: export a backup before updating, and install the new signed APK **over** the existing installation. Do not uninstall or clear app data. If Android refuses an update, stop and investigate rather than removing the old app.

The release also contains a ZIP and an APK SHA-256 checksum for integrity verification. The in-app updater verifies download integrity, package identity and signing certificate. Older alpha builds may not discover beta prereleases reliably; use the manual APK upgrade above.

## Privacy and ownership

- No ads, mandatory accounts or tracking in local reading.
- Local reading works offline; optional server connections, online downloads and backups are user-controlled.
- Saved SMB and Kavita logins are opt-in, encrypted using Android Keystore and excluded from backup exports. Forget them from Sources at any time. Use HTTPS for Kavita and a trusted LAN or VPN for SMB; encryption at rest does not encrypt network traffic.
- Your publication files and reading data are yours. Portable ZIP export is available, even without GoblinEngine integration.
- Optional automated GoblinSync archives contain reading metadata, not copies of your whole ebook library. Keep an independent copy of the original publication files as well.
- Use only publications you are entitled to read. DRM-protected books are not supported.

## The Goblin ecosystem

![Illustrated Goblin ecosystem: BookGoblin and GoblinReader are independent apps supported by GoblinEngine](docs/images/ecosystem.jpg)

*Concept artwork; the phone mockups here are illustrative, not screenshots or a shared database diagram.*

| Project | Role |
| --- | --- |
| **GoblinReader** | Read and explore your books and comics. |
| [BookGoblin](https://github.com/RobinV87/BookGoblin) | Catalogue your collection, reading history and wishlist. |
| [GoblinEngine](https://github.com/RobinV87/GoblinEngine) | Shared infrastructure for local-first data, backups and app integration. |

## Feedback and development

[Visual asset notes](docs/images/README.md) describe screenshot provenance and promotional artwork.

GoblinReader is publicly developed and currently in beta. If you find a problem, [open an issue](https://github.com/RobinV87/GoblinReader/issues) with your Android version, app version and steps to reproduce it. Please leave private book excerpts, personal library data and credentials out of reports.

The Android app is built with Kotlin, Jetpack Compose and Readium for EPUB rendering. See [beta acceptance and known release gates](BETA_ACCEPTANCE.md), [GoblinHoard beta.17 acceptance](docs/goblinhoard-beta17-acceptance.md), [GoblinSense](docs/GOBLINSENSE.md), [Comic Reader](COMIC_READER.md), [backup and recovery](GOBLINSYNC.md) and [data integrity](DATA_INTEGRITY.md) for technical details. Physical-device acceptance and independent backups remain important during beta.

If you enjoy the app, an optional support link is available in the app. Donations are voluntary and never unlock features.
