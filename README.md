# GoblinReader

Offline-first Android reader for DRM-free EPUB books, CBZ and CBR comics. Designed for phones and tablets, independent of BookGoblin with optional GoblinEngine integration.

## Current status

Baseline: v0.1.0-alpha.34. The application is in active alpha development.

- Local library and optional network libraries, including SMB and Kavita.
- Custom typography, reading themes, focus mode and adaptive layouts.
- Living Codex: locally generated, spoiler-scoped character and world profiles with source passages.
- Goblin Lexicon: optional downloadable English dictionary and on-device translation from the text-selection menu.
- Signed releases and in-app updates.

## Roadmap to 1.0

See [TODO.md](TODO.md) for the active checklist, priorities and acceptance criteria.

| Phase | Scope |
| --- | --- |
| 7A | Reading essentials: bookmarks, notes, highlights and page-based progress |
| 7B | Goblin Lexicon: vocabulary and additional dictionary packs |
| 7C | Living Codex: accuracy, discoveries, spoiler safety and performance |
| 7D | Comics and manga: feature audit and device testing |
| 7E | Release hardening, accessibility, backups and signed upgrade verification |

Phase 7A is the next development priority. [PHASE1.md](PHASE1.md) is retained as historical planning material.

## Principles

No mandatory accounts, tracking or mandatory network access for local reading. User-owned files. Android Storage Access Framework. Readium Kotlin for EPUB rendering; separate comic rendering and shared reading-state abstractions. Optional downloads and network integrations remain user-controlled. Never execute untrusted publication scripts or allow unsolicited network requests.

## Releases

See [GitHub Releases](https://github.com/RobinV87/GoblinReader/releases) for signed app packages. Alpha releases may contain defects; consult release notes and keep backups.
