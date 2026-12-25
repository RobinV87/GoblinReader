# GoblinReader — Road to 1.0

Baseline: v0.1.0-alpha.46 (24 December 2026). Midnight mode is merged; device acceptance pending. Alpha.47 comic polish passed CI; alpha.48 data integrity builds on it.
This is the active development checklist. Historical Phase 1 material is retained in PHASE1.md.

**Status convention:** Checked in the shipped baseline means implemented, not fully acceptance-tested. Check off remaining tasks only when the corresponding code is merged and the relevant acceptance checks pass. Record PRs and known gaps alongside each completed task.

## Shipped foundation

- [x] DRM-free EPUB reading, local library, metadata and reading-position persistence.
- [x] Reading themes, typography controls and distraction-free mode.
- [x] Adaptive phone/tablet reader chrome and landscape spreads.
- [x] CBZ/CBR comic reader.
- [x] Network library connectivity, including SMB and Kavita.
- [x] Optional GoblinEngine/BookGoblin bridge foundation.
- [x] Local spoiler-scoped search and Living Codex profiles, aliases, discoveries and evidence.
- [x] Goblin Lexicon: optional English WordNet dictionary and on-device translation, accessible through text selection; language/download management.
- [x] Signed APK distribution and in-app update mechanism.

These are shipped capabilities; full compatibility, optional integration, and migration coverage remain release-hardening tasks.

## Phase 7A — Reading essentials (implementation shipped in PRs #40–44; acceptance pending)

- [ ] Recover and reconcile bookmarks and editable notes from [PR #17](https://github.com/RobinV87/GoblinReader/pull/17); do not blindly merge the stale branch.
- [ ] Add persistent text highlights with selectable colors, editing, deletion and jump-to-source navigation.
- [ ] Add chapter/section and book percentages, publisher page markers or estimated edition pages, stable EPUB locations and section screen pagination; configurable display modes without time estimates.
- [ ] Verify annotation persistence across restart, font changes, orientation, updated rendering and backup/restore. Preserve existing library and reading progress.

## Phase 7B — Goblin Lexicon (PRs #45–47; offline acceptance pending)

- [ ] Personal vocabulary collection: save dictionary entries and translations, review, search and remove saved words.
- [ ] Additional optional dictionary packs (prioritize Dutch, German, French and Spanish where suitable licensed datasets exist); manifest, checksums, attribution, install/remove and language selection.
- [ ] Custom dictionary imports: choose and document supported formats, validate inputs and keep imported data local.
- [ ] Verify airplane-mode lookup and translation with downloaded assets, graceful missing-pack states, download failure recovery and storage cleanup.

## Phase 7C — Living Codex (PRs #48 and #50; accuracy/performance acceptance pending)

- [ ] Improve grounded descriptions and entity recognition across multiple books and genres.
- [ ] Improve relationship extraction; distinguish explicit facts from co-occurrences.
- [ ] Extract meaningful chronological developments, reduce duplication between overview and discoveries, preserve source links.
- [ ] Benchmark cold/warm lookup and memory use with long novels; preserve bounded caching and responsiveness.
- [ ] Add spoiler regression cases for unread text, aliases, counts, relationships, partial pages, backtracking and explicit whole-book opt-in.

## Phase 7F — Library organisation

- Implemented in PR #49: virtual folders, metadata editing, series, sorting and filtering.
- [ ] Verify device navigation and backup restoration.
- [ ] Optional BookGoblin metadata bridge improvements.

## Phase 7G — Midnight reading

Track [issue #51](https://github.com/RobinV87/GoblinReader/issues/51).
- Alpha.46 implements an AMOLED EPUB theme, local-time schedule, warm ink, reader-only brightness, dimming and manual exit.
- [ ] Verify phone/tablet appearance, transitions, selection and source dialogs, accessibility, restart and brightness restoration on device. No claim of equivalence to e-ink.

## Phase 7D — Comics and manga

Track existing wishlist [issue #2](https://github.com/RobinV87/GoblinReader/issues/2). EPUB is the primary product; maintain reliable secondary comic support rather than expand to a universal renderer. See COMIC_READER.md.

- [ ] Audit CBZ/CBR support, spreads, RTL manga, continuous vertical/webtoon reading, zoom/pan/fit, navigation, progress, ComicInfo metadata and covers; implement confirmed gaps.
- Deferred beyond 1.0: dedicated fixed-layout EPUB/PDF support, automatic panel detection and advanced webtoon rendering. Existing vertical scroll remains supported.
- [ ] Verify phone/tablet portrait and landscape, large archives, bounded cache/prefetch, safe archive handling and low-memory recovery.

## GoblinSync S3 — Metadata recovery pilot

Alpha.50 proposes encrypted reading-data backup and explicit recovery through GoblinEngine 0.4.0-alpha.2. See GOBLINSYNC.md. Publication-file transfers and full cross-device conflict resolution remain future work; device acceptance is pending.

## Phase 7E — Release hardening

Alpha.48 proposes checksummed backup v2 with v1 import, staged validation, rollback on ordinary failures, ordered user Codex override backups, and durable reading anchors during temporary lookups. See DATA_INTEGRITY.md. Acceptance is not complete until CI and physical-device tests pass.

- [ ] Verify backup/restore and migration of library, reading positions, sessions, annotations, vocabulary and user Codex overrides as applicable; document what is excluded.
- [ ] Verify reading-position reliability across rotation, font/spacing changes, app restart, upgrades and server-backed content.
- [ ] Verify optional network/engine integrations, offline fallback, authentication failure handling and no mandatory accounts.
- [ ] Benchmark performance, memory and battery on representative phones and tablets, including Galaxy A55 and Tab S9 where available.
- [ ] Accessibility: large font sizes, TalkBack labels, touch targets, contrast and focus navigation.
- [ ] Final UI consistency across reader, library, comics, settings, Codex and Lexicon; verify light/dark/sepia themes.
- [ ] Audit privacy, dependency and dataset licenses/attribution, untrusted publication/archive handling and explicit network actions.
- [ ] Update user documentation, troubleshooting and release notes; document known limitations.
- [ ] Verify signed upgrade from current alpha without uninstall or data loss; enforce unique versionName/versionCode and release tags.
- [ ] Release candidate: green CI (unit tests, lint, build and applicable integration tests), manual acceptance on phone/tablet, no known blocking defects; publish 1.0 only after review.

## Working rules

- Keep reading, dictionaries, and translation offline after optional downloads wherever supported. No mandatory accounts, trackers, subscriptions or cloud book processing.
- Preserve user-owned books, locators, backups and existing settings. Never discard data to fix a migration.
- Keep Codex spoiler-safe by default; only explicitly opted-in lookups may use unread material.
- Prefer small cohesive PRs with regression coverage. Bump versions for app releases, not documentation-only changes. Update this checklist with each completed phase.

## GoblinSync S4 — Google Drive pilot

Alpha.51 upgrades the shared engine to 0.4.0-alpha.3. Manual Drive archives and explicit recovery are optional; Google OAuth on signed devices and disaster recovery acceptance remain pending. See GOBLINSYNC.md.

## Living Codex indexing progress (alpha.53)

- Show eight real processing stages, a weighted estimated percentage and actual work counters in the entity browser and selected-text lookup (including explicit whole-book mode).
- Text extraction reports reading-order sections containing text and extracted passages; graph building reports readable-prefix passages, alias groups, fact sources and connection passages. Uncountable operations report their stage and activity, not synthetic timer-based progress.
- Cache hits skip completed work. Percentages describe approximate processing progress, not the percentage of the story read or a time remaining estimate. The bar disappears only when results are ready, an error is shown or the dialog closes. No names or future passage contents are exposed in progress labels.
- Device acceptance: open a long unindexed book near 90% read, open Codex, observe live stage changes, cancel/reopen during indexing, verify cached lookup and explicit rebuild, test selected-text and whole-book modes, and confirm future entities remain hidden. Unit coverage added; signed device acceptance remains pending.

## Living Codex character classification and evidence (alpha.54)

- Prefer observed title aliases and entity-specific actions over unrelated nearby species words; species classification requires a name cue or direct identity predicate. Extract explicit occupational roles, including palaeontologist/paleontologist.
- When no structured overview is extracted, show up to three already spoiler-scoped source excerpts, clearly not inferred facts. Keep Personal Codex independent. No external AI or future-book knowledge.
- Index version 3 invalidates generated indices; source books, reading positions and user notes/overrides remain intact. A one-time rebuild may take longer. Regression tests use synthetic passages; actual long-book acceptance pending.

## S5 — Keyless Drive and Codex quality (alpha.55)

- Standard Drive vault: upgrade to engine 0.4.0-alpha.4, no recovery key for new standard backups or their restore. Engine package publication is a prerequisite. Legacy encrypted archives and self-hosted encryption stay compatible.
- Codex: prefer entity-specific narrative evidence over speech attributions, deduplicate before limiting evidence and recognize explicit age appositions and eyewear. Rebuild generated index only; preserve personal edits. Actual-book acceptance remains pending: inspect Tim near 90% read, compare cited excerpts, and verify an unread distinctive fact is absent. Rule-based extraction does not guarantee a comprehensive narrative summary.
- [ ] Verify alpha.55 CI, signed upgrade, code-free Drive backup and restore on two disposable installations, and real-book Codex quality. Automatic Drive backups and book file recovery remain separate work.

## Alpha.57 — Living Codex facts-first journal

Remove the generated overview, generic excerpt fallback and duplicate timeline from the visible profile. Present direct source-backed facts from the complete readable fact set, grouped by category with expandable rows. Preserve Personal Codex, known names, explicit premise context, spoiler cutoff and offline operation. New extraction covers explicit family appositions, ordinal kinship, named offices, birthplace and succession without guessing or treating nearby names as relationships. No local/cloud language model. Generated index v6; personal data stays unchanged. Device acceptance: Maia and Tim profiles should be evaluated for meaningful evidence, correct attribution, navigable sources and absence of unread facts; if insufficient, prefer a modest factual journal rather than a fabricated summary. CI and device acceptance remain pending.

## Alpha.58 — Living Codex 2.0 personal-journal foundation

- LC2A: retire automatic fact and co-occurrence extraction from active graph building and profile UI; keep regression-tested legacy code inactive. Generated index v7.
- LC2B: user-authored descriptions and named attributes use existing spoiler-aware personal record storage and backup merge.
- LC2C (partial): selection-menu Add to Codex attaches a verified quote to an existing suggested entity; manual entity creation remains pending.
- [ ] CI, signed upgrade, old note migration, backtracking and backup/restore device acceptance.
- [ ] Durable user entity UUID mapping, manual creation and category confirmation, explicit relationship records, journal dashboard, portable exports, and subsequent generic GoblinEngine extraction. No LLM, online search or new engine dependency.

## Alpha.59 — LC2C permanent entities

- Manual creation, custom categories, exact-ID suggestion adoption, UUID-backed profile navigation and editing, selection attachment to saved/new profiles.
- Reuse the validated Personal Codex record store and existing GoblinSync adapter. Existing notes are not silently reassigned based on text/name similarity. No new GoblinEngine release.
- [ ] Verify CI, physical device creation/adoption, signed update, rebuild, backtracking and backup restoration.
- Next: explicit user-linked relationships, richer journal dashboard, saved aliases/entry management, backup hardening, reusable GoblinJournal extraction after acceptance.

## Alpha.60 — LC2D manual relationships

- Directed, user-authored links between permanent UUID entries, standard/custom labels, optional explanation, edit/delete, clickable endpoint navigation and book-wide relationship listing.
- Both endpoints plus the link must pass the spoiler shield; link tombstones use the existing backup merge. No automatic inference, external calls or new engine package.
- [ ] CI, signed upgrade, two-way navigation, backtracking, deletion and backup/restore device acceptance.
- Next: book-wide wiki dashboard (LC2F), migration/backup hardening (LC2E), generic journal model extraction (LC2G). Relationship graph and link-specific attached passages deferred.

## Alpha.61 — LC2F wiki dashboard

- Default Living Codex entry point: category overview, recent saved profiles, searchable entries, relationships and journal, plus separate entity discovery. Counts/search use only spoiler-visible saved records. No schema or GoblinEngine dependency changes.
- [ ] CI, signed upgrade and physical device checks: empty state, custom categories, cross-tab search, profile navigation, edit/delete refresh, whole-book reveal and return, backtracking and restored content.
- Next: LC2E backup/restore hardening, LC2G reusable GoblinJournal primitives, beta acceptance. Visual graph and source attachments on links remain deferred.

## Alpha.62 — backup and recovery hardening

- Engine 0.4.0-alpha.5: account-bound opt-in WorkManager Drive uploads, daily/3-day/weekly cadence, network constraint, non-destructive archive safety cap, verified read-back, status, disable without authorization, standard archive preflight and content binding.
- Reader: read-only metadata counts/conflict preflight, repeat merge validation, graph endpoint audit and verified local recovery ZIP. Existing standard no-code and optional encrypted modes remain.
- [ ] Engine CI and package publication; Reader engine-enabled CI and signed upgrade.
- [ ] Device acceptance including silent authorization, cap, re-consent/account mismatch, restore preview, clean restore, conflicts and wiki integrity.
- Deferred: full publication file cloud backup, automatic pruning, interactive position conflict resolution, encrypted archive preview, shared GoblinJournal extraction.

## Alpha.63 — Local Hoard

- Engine 0.4.0-alpha.6: SAF persistent local folder, manual and periodic metadata backups, offline operation, verification/history/preview, non-destructive cap, disconnect/disable.
- Reader: standalone metadata/full ZIP export, streamed read-back fingerprint, review/cancel restore, local safety ZIP and revalidation.
- [ ] Engine CI and publication; Reader standalone and engine-enabled CI; signed upgrade and offline/removable-storage device acceptance.
- Next: alpha.64 native NAS destinations and alpha.65 reusable GoblinJournal. Automatic full-library export, local retention deletion and interactive conflict reconciliation deferred.


## Alpha.64 — NAS Hoard

- Engine 0.4.0-alpha.7: SMB2/3 signed and HTTPS WebDAV standard metadata archive destinations, encrypted device-local credentials, connection test, opt-in periodic backup, read-back verification, cap, history, preview and recovery.
- Reader uses existing metadata adapter, validation, conflict checks and local safety ZIP. No changes to Codex storage schema.
- [ ] Engine CI including Samba round trip, credential instrumentation, publish package, Reader engine-enabled CI and signed release.
- [ ] Real device acceptance for both NAS transports, failures and fresh-device recovery. Keep independent backup.
- Next: alpha.65 GoblinJournal extraction; defer automatic full-library NAS backups and native SMB directory browsing.


## Alpha.65 — LC2G shared GoblinJournal

- Engine 0.4.0-alpha.8: generic scoped records, structural validation, graph audit, legacy merge policy, reusable JSON codec and journal-ID-bound versioned envelope API.
- Reader uses shared model and codec; reader-specific spoilers, EPUB anchors, per-book storage, wiki and backup format retained. Standalone source fallback matches pinned engine code.
- [ ] Engine CI and package publication; standalone and engine-enabled Reader CI; signed upgrade with existing Codex data; verify restore from pre-alpha.65 archives.
- [ ] Feature freeze after acceptance. Independent security and reliability audit, physical device backup/recovery matrix, performance and accessibility testing. No new consumer app integrations until verified.


## Beta 1 — stabilization and feature freeze

- Reader version 0.1.0-beta.1, versionCode 66; keep GoblinEngine 0.4.0-alpha.8.
- Fix alpha/beta/RC/stable version ordering, prerelease discovery and stable-channel isolation.
- Bound release metadata, restrict update asset URLs and HTTPS redirects; retain APK signature and checksum checks.
- Require Engine-enabled CI before signed release. Publish alpha/beta/RC as prereleases, never overwrite tags.
- [ ] Independent audit of Reader and Engine, [beta acceptance matrix](BETA_ACCEPTANCE.md), physical-device tests, performance baselines, accessibility.
- [ ] Resolve P0/P1 defects before RC. No new feature expansion.
- [ ] Separate Engine release automation design: publish only approved unused versions after all required checks; do not weaken package immutability or publish on arbitrary PRs.
