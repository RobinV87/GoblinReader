# GoblinSense — adaptive reading

In the EPUB reader, open Reading settings → Adaptive reading → GoblinSense → Enable learning.

## Learning and privacy
The device-local profile records completed active intervals of at least one minute using the existing ReadingClock. Intervals end on focus loss or pause, so they are not whole-book sessions. History is limited to 120 recent intervals within 30 days. Manual appearance choices (normal brightness, font, font size, margins, line spacing, Midnight brightness, ink color/intensity and extra dim) are grouped by four local six-hour dayparts. At most one observation per setting/daypart/day is used. At least three distinct days and 75% agreement, both by day count and weighted agreement, are required. The most recent seven days have weight 3, days 7–13 weight 2, and older days weight 1. Numeric suggestions use an observed weighted median; categorical choices use a weighted mode. The reported confidence is weighted agreement, not a probability of correctness.

Learning is off by default. Existing enabled profiles default to Suggest. Reset and disable delete only the separate private profile, including approvals and mode; ordinary reading history, marks, books and manual preferences are unchanged. No network request, background job, book content or book identifiers are needed. System brightness clears learned normal brightness samples and approvals. No cross-device sync.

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

## Deferred
Ambient-light sensors, WPM (requires reliable word-position mapping), chapter estimates, cross-device learning and optional export. No new release or version bump in this branch.
