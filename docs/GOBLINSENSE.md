# GoblinSense — first milestone

In the EPUB reader, open Reading settings → Adaptive reading → GoblinSense → Enable learning.

The device-local profile records completed active intervals of at least one minute using the existing ReadingClock. Intervals end on focus loss or pause, so they are not whole-book sessions. History is limited to 120 recent intervals within 30 days. Manual appearance selections (normal brightness, font, font size, margins, line spacing) are grouped by four local six-hour dayparts. At most one observation per setting/daypart/day is used. At least three distinct days and 75% agreement within a setting-specific tolerance are required for suggestions. Applying suggestions is explicit and does not itself count as a manual observation.

Learning is off by default. Reset and disable delete only the separate private profile; they do not delete ordinary reading history, marks, books or preferences. The separate preference file is not intentionally exported or synced. No network request, background job, book content or book identifiers are needed. System brightness clears learned normal brightness samples. The profile does not override Midnight Mode.

## Acceptance checks
- Disabled by default; enabling does not import historical sessions.
- Read for a minute, leave the reader, reopen and inspect interval count.
- Change a setting several times in one day: no suggestion manufactured.
- Reset/disable during an interval: its old token cannot repopulate the profile.
- Accept a suggestion explicitly: existing appearance controls apply it.
- Confirm bookmarks and locators survive appearance changes and reopening.
- Verify Midnight Mode and comic reading remain unaffected.
- Run unit tests and both existing build variants.

## Deferred
Automatic adaptation, Midnight-specific learning, ambient-light sensors, WPM (requires reliable word-position mapping), chapter estimates, cross-device learning and optional export. No new release or version bump in this branch.
