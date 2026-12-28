# GoblinSense — adaptive reading

In the EPUB reader, open Reading settings → Adaptive reading → GoblinSense → Enable learning.

## Learning and privacy
The device-local profile records completed active intervals of at least one minute using the existing ReadingClock. Intervals end on focus loss or pause, so they are not whole-book sessions. History is limited to 120 recent intervals within 30 days. Manual appearance choices (normal brightness, font, font size, margins, line spacing, Midnight brightness, ink color/intensity and extra dim) are grouped by four local six-hour dayparts. At most one observation per setting/daypart/day is used. At least three distinct days and 75% agreement, both by day count and weighted agreement, are required. The most recent seven days have weight 3, days 7–13 weight 2, and older days weight 1. Numeric suggestions use an observed weighted median; categorical choices use a weighted mode. The reported confidence is weighted agreement, not a probability of correctness.

Learning is off by default. Existing enabled profiles default to Suggest. Reset and disable delete only the separate private profile, including approvals and mode; ordinary reading history, marks, books and manual preferences are unchanged. No network request or book content is needed for appearance learning; Pace is separately opt-in and uses local book identifiers. System brightness clears learned normal brightness samples and approvals. No cross-device sync.

## Modes
- Observe: learn only.
- Suggest: inspect suggestions, apply once to manual defaults, or approve an exact setting/value for its current daypart.
- Adapt: automatically apply only still-confident, exactly approved values when opening the reader. Each opening takes a snapshot; recreation restores that snapshot rather than recomputing it. Automatic values are reader-instance overrides, not writes to manual defaults. Existing Midnight schedule remains authoritative; Midnight values affect only the Midnight palette. No periodic typography adjustment.
- Manual lock: immediately restore manual defaults and pause adaptation across future openings, while continuing to learn. Unlocking takes effect at next opening.
- Deliberate manual corrections remove the active override and revoke mismatched approval; a newly learned value requires new approval. Apply once is explicit and does not itself count as a learning observation.

## Acceptance checks
- Disabled by default; enabling does not import historical sessions.
- Read for a minute, leave the reader, reopen and inspect interval count.
- Change a setting several times in one day: no suggestion manufactured.
- Reset/disable during an interval: its old token cannot repopulate the profile.
- Confirm Observe never applies, Suggest never applies automatically, Adapt without approval never applies.
- Approve a suggestion and reopen within the same daypart in Adapt mode; confirm displayed appearance, dashboard and setting controls reflect the temporary override.
- Reopen in a different daypart with no approval: manual defaults remain.
- Rotate screen, background/resume, cross daypart: no unrequested typography changes within the open reader.
- Manually change an adapted value: it overrides immediately and removes conflicting approval.
- Lock, disable or reset while an override is active: manual defaults return; no new automatic setting until conditions are met.
- Save Midnight settings: only changed appearance fields persist/learn; normal profile and schedule remain independent. Cancel does not learn.
- Verify bookmarks, locators, highlights and comic reading remain unaffected.
- Run unit tests and both existing build variants.

## Pace (Phase 3)
Enable separately under GoblinSense → Enable reading pace learning. This opt-in adds device-local book IDs (existing SHA-256 library keys), day, estimated words and elapsed milliseconds to the separate GoblinSense profile. It does not store text or locators, upload information or require new dependencies. Disable Pace to delete its samples without deleting appearance learning; resetting or disabling GoblinSense deletes both. No historical import.

Pace counts words from the existing extracted EPUB text index and interpolates cumulative word offsets between resource progression anchors. The index is built off the UI thread, not persisted a second time. Sparse, ambiguous or non-monotonic resource anchors produce no position estimate. Word tokenization is approximate and aimed at prose using spaces; estimates are not exact for every language or publication. Section/chapter labels reuse the reader's existing TOC classification; sections with several chapters are explicitly called sections. This is not a publisher page count.

Only forward movement within one resource with an eligible touch page-turn gesture and foreground window focus is eligible. Reject intervals outside 5–180 seconds, 20–900 words, or 60–650 WPM. Reset baseline on focus loss, pause, focused-layout change or opt-in/reset. Preview passages are excluded. This heuristic reduces skipping and inactivity bias but does not detect whether someone is literally looking at the screen; some real reading (including non-touch turns or chapter boundaries) is excluded conservatively. The existing active reading interval history remains the basis for typical session suggestions.

A rate needs at least five eligible samples, 400 words and 90 seconds; prefer current book data, otherwise use across-book data. Established means at least 20 eligible turns and 2,000 estimated words, not statistical certainty. Use aggregate words / elapsed time for WPM. Retain at most 240 intervals in the last 30 days. Footer can be hidden and is visible in focused reading when enabled. It reports approximate current section/chapter and book remaining time; no estimate until enough data and a usable position exist.

### Pace acceptance
- Enable and disable Pace independently; confirm disable/reset removes learning data and footer without altering bookmarks or appearance preferences.
- Test EPUBs with several unequal sections; ensure sparse anchors result in an unavailable estimate, not an invented number.
- Read normally until enough eligible samples exist; check that speed and remaining time appear, and switch between two books to observe fallback and book-specific profiles.
- Rapid page skips, backward turns, navigation from contents/search/Codex, backgrounding and long inactivity must not inflate learning.
- Toggle focus and footer, rotate and return from dialogs; verify reading position and layout remain correct.
- Test API 26 and 35 and both existing build variants; use manual device checks for touch gesture and Readium locator behavior.

## Deferred
Ambient-light sensors, richer chapter boundaries for multiple chapters per EPUB resource, non-touch pace sampling, cross-device learning and optional export. No new release or version bump in this branch.
