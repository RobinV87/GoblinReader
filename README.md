# GoblinReader

Offline-first Android reader for DRM-free EPUB books, CBZ and CBR comics. Designed for phones and tablets, independent of BookGoblin with optional GoblinEngine integration.

## Current status

Beta 6 candidate (0.1.0-beta.6, Android build 71). Refined Reading Room settings and an optional external PayPal support link are included; publication and physical-device acceptance remain separate from implementation.

- Local EPUB and comic library, optional SMB and Kavita libraries.
- Custom typography, reading themes, focus mode and adaptive layouts.
- Living Codex: personal wiki, permanent entities, descriptions, attributes, relationships and spoiler-scoped source passages.
- GoblinSense: opt-in, device-local habit learning, approved adaptive appearance and Midnight profiles, reading pace estimates, ambient-light adaptation, and spoiler-safe return-to-book refreshers. See [GoblinSense documentation](docs/GOBLINSENSE.md).
- Goblin Lexicon: optional downloadable English dictionary and on-device translation.
- Local, SMB, HTTPS WebDAV, Google Drive and self-hosted metadata backups in the Engine-enabled build, plus manual portable metadata/full-library ZIPs.
- Signed updates with checksum, package identity and signing certificate verification.

See [BETA_ACCEPTANCE.md](BETA_ACCEPTANCE.md) for the release gates. Beta builds are not stable releases. Keep an independent backup and use a disposable library for recovery testing.

**First beta upgrade:** alpha.65's updater cannot discover GitHub prereleases reliably. Download the signed beta APK from the Releases page once published and install it over the existing signed installation; do not uninstall or clear app data. The beta includes corrected update discovery.

## Principles

No mandatory accounts, tracking or mandatory network access for local reading. User-owned files. Android Storage Access Framework. Readium Kotlin for EPUB rendering; separate comic rendering and shared reading-state abstractions. Optional downloads and network integrations remain user-controlled. Never execute untrusted publication scripts or allow unsolicited network requests.

## Releases

### Beta 6 — Reading Room polish

- Grouped settings with compact themed action rows, adaptive appearance controls and readable tablet width.
- Discreet, voluntary PayPal coffee tip in the Den footer, using the existing SheetGoblin recipient. No payment SDK, account, prompts, tracking integration or feature restrictions. Opens PayPal only when tapped.
- Existing GoblinSense consent, library recovery and signed update flows are retained.

### Beta 5 — GoblinSense Awakening

- Optional Home shortcut and width-aware reader toolbar shortcut, both off by default.
- App Settings overview with current learning status and explicit access to the existing reader controls.
- No automatic onboarding or learning consent; no new dependencies, permissions, or background work.

### Beta 4 — GoblinSense

- Phase 1: offline habit learning and appearance suggestions.
- Phase 2: Observe, Suggest and Adapt modes with explicit approvals and manual overrides.
- Phase 3: personalized reading pace and time estimates.
- Phase 4: optional ambient-light learning and gradual approved brightness adaptation.
- Phase 5: optional spoiler-safe memory refreshers based on already-read passages.

Learning is opt-in and device-local. No cross-device learning sync or generated plot summaries. Test sensor behavior, battery use, reading position and spoiler boundaries on real devices; keep a backup before upgrading. Existing signing and release gates remain unchanged.

See [GitHub Releases](https://github.com/RobinV87/GoblinReader/releases) for signed app packages. Alpha releases may contain defects; consult release notes and keep backups.
