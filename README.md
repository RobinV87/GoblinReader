# GoblinReader

Offline-first Android reader for DRM-free EPUB books, CBZ and CBR comics. Designed for phones and tablets, independent of BookGoblin with optional GoblinEngine integration.

## Current status

Beta 1 candidate (0.1.0-beta.1). Feature freeze: stabilization and acceptance testing only.

- Local EPUB and comic library, optional SMB and Kavita libraries.
- Custom typography, reading themes, focus mode and adaptive layouts.
- Living Codex: personal wiki, permanent entities, descriptions, attributes, relationships and spoiler-scoped source passages.
- Goblin Lexicon: optional downloadable English dictionary and on-device translation.
- Local, SMB, HTTPS WebDAV, Google Drive and self-hosted metadata backups in the Engine-enabled build, plus manual portable metadata/full-library ZIPs.
- Signed updates with checksum, package identity and signing certificate verification.

See [BETA_ACCEPTANCE.md](BETA_ACCEPTANCE.md) for the release gates. Beta builds are not stable releases. Keep an independent backup and use a disposable library for recovery testing.

**First beta upgrade:** alpha.65's updater cannot discover GitHub prereleases reliably. Download the signed beta APK from the Releases page once published and install it over the existing signed installation; do not uninstall or clear app data. The beta includes corrected update discovery.

## Principles

No mandatory accounts, tracking or mandatory network access for local reading. User-owned files. Android Storage Access Framework. Readium Kotlin for EPUB rendering; separate comic rendering and shared reading-state abstractions. Optional downloads and network integrations remain user-controlled. Never execute untrusted publication scripts or allow unsolicited network requests.

## Releases

See [GitHub Releases](https://github.com/RobinV87/GoblinReader/releases) for signed app packages. Alpha releases may contain defects; consult release notes and keep backups.
