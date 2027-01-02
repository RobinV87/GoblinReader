# Beta acceptance and release gates

For the GoblinHoard beta.17 candidate, use the additional
[comic-specific acceptance checklist](docs/goblinhoard-beta17-acceptance.md).
The original baseline below remains historical; its unchecked items are
not evidence of acceptance.

## Original beta.1 baseline

Status: candidate, not independently audited or device-certified. Feature freeze.
Baseline: signed alpha.65, Engine 0.4.0-alpha.8. Candidate: 0.1.0-beta.1 (versionCode 66).
Do not uninstall the existing signed app. The old updater does not reliably discover prereleases: manually install the signed beta APK from GitHub after publication. Verify SHA-256 and signing continuity. Keep an independent portable ZIP first.

## Build and upgrade

- [ ] Standalone and Engine-enabled unit tests, lint, debug assembly, Samba integration.
- [ ] Android instrumentation on API 26 and 35: restore rollback and settings navigation.
- [ ] Signed release verification; clean install and in-place alpha.65 upgrade.
- [ ] Beta updater discovers a newer complete prerelease; stable does not enter testing channel; invalid checksum or signature rejects installation.
- [ ] Standalone local ZIP export works without Engine, account or network.

## Device acceptance (use disposable test libraries)

For every case record device/API, build, storage provider, exact steps, expected/observed result, pass/fail, and issue link. Never restore first onto the only copy of a real library. No real credentials or private book passages in logs or reports.

| Area | Acceptance |
| --- | --- |
| EPUB | Import, open, resume, backtrack, page turns, fonts, margins, themes, focus mode, rotation, process restart, highlights and notes |
| Comics | CBZ/CBR import, page order, image scaling, navigation, progress, large and damaged archive rejection |
| Library | Sort/search/filter, local and network books, SMB/Kavita auth failure, downloads, offline use |
| Codex | Old notes/IDs survive upgrade, create/edit entities and links, attach passage, rebuild index, hidden counts/search/links, backtracking and explicit whole-book reveal |
| Lexicon | Offline dictionary, vocabulary persistence, optional translation download and failure handling |
| Local ZIP | Metadata and full export, checksum read-back, cancel preview, clean restore, no overwrite, malformed and truncated archive rejection |
| Local folder | Airplane mode, persistent permission, SD/USB if present, unmounted destination, cap, disable, verified history and fresh install restore |
| NAS SMB | Signed Samba/NAS, invalid credentials, network loss, create-only, cap, verified read-back, exact preview and restore |
| NAS WebDAV | Valid HTTPS, invalid certificate, redirect refusal, compliant conditional PUT, listing scope, disconnect, fresh install recovery |
| Drive | Standard no-code backup and recovery, account mismatch/revocation, background consent, cap, disable, optional legacy encrypted restore |
| Self-hosted | Authentication, conflict behavior, network interruption, no silent overwrite, recovery from independent copy |
| Recovery | Conflicting positions/overrides, dangling links and tombstones, safety ZIP, failed final commit, process death and repeat restore |
| Accessibility | TalkBack, large text, focus order, touch targets, portrait/landscape, contrast and small-screen scrolling |
| Performance | Measure cold open, page turn, index duration, memory and battery on phone and tablet; compare against alpha.65 using same books |

## Independent review brief

Review exact Reader and Engine commit SHAs. Report evidence (file/line and reproducible test), severity, impact and proposed fix. Do not edit the source before the findings are recorded. Review threat model and data flow, especially untrusted publications/archives, network credentials, transport trust and redirects, local and remote create-only guarantees, backup confidentiality and integrity, rollback/process death, WorkManager consent and scheduling, Codex scope bypass, timestamp conflicts and collision behavior, exported components, release signing and dependencies. Include usability and resource regressions. Distinguish tested findings from hypotheses.

## Go/no-go

P0: data loss, credential disclosure, unauthorized writes, exploitable security issue, unrecoverable crash, or broken upgrade. P1: core reading, backup/recovery, spoiler safety or accessibility failure. No RC while P0/P1 remains unresolved. Beta is permitted only as an explicitly experimental test build after CI and signed release checks, not as evidence of stable readiness. Record independent review findings, actual device results and known limitations before RC.

Engine package publishing automation is a separate engineering task; keep manual verified publication for this candidate rather than changing the shared supply chain during a feature freeze.
