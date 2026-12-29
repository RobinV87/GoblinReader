# GoblinSense — adaptive reading

In the EPUB reader, open Reading settings → Adaptive reading → GoblinSense → Enable learning.

## Awakening — optional discovery (beta.5)
Find GoblinSense from app Settings → Reading intelligence → GoblinSense, or use the existing Reading settings → Adaptive reading entry within an EPUB. The app Settings overview explains the feature and shows existing local reading intervals, suggestions, pace (if available for a selected EPUB), and module states. Reader controls opens the existing panel in the last opened EPUB, or another available EPUB when needed. No automatic onboarding dialog is shown. No book is opened unless the reader explicitly asks.

Both Home and reader toolbar shortcuts are independent, off-by-default presentation preferences. Toggle either in the app overview or in the EPUB GoblinSense panel under Shortcut visibility. Pinning does not enable learning, grant module consent, or change existing learning settings. Disabling learning still deletes the learning profile as before; shortcut visibility is independent and can be turned off separately.

The compact Home shortcut sits below the primary reading card and displays only learning/mode state. Detailed profile reads occur only on opening the overview. No new sensors, jobs, network calls, indexing, permissions, or learning algorithms. The toolbar shortcut appears only at widths of at least 360dp, hides with the existing focus-mode toolbar, and does not add another row. On narrow screens the regular settings entry remains available. When seven controls fit but text labels may be cramped, show icons with accessibility labels.

### Awakening acceptance
- Fresh install or upgrade: both shortcuts are off, no onboarding popup, Home and reading canvas unchanged, learning consent unchanged.
- Pin Home only, then reader only, then both, then neither. Return from the EPUB panel and confirm Home state refreshes. Verify selections survive restart.
- Cancel the reader shortcut dialog: no changes. Verify neither shortcut enables learning or any module.
- Open the overview without a book; it explains that an EPUB is required for reader controls. With an EPUB, open controls explicitly and confirm reading position is retained.
- On 320dp / 360dp phones, landscape, tablets and large text, verify toolbar sizing, accessible button names and unchanged Midnight long press on Settings. Focus mode hides the toolbar.
- With learning disabled or no pace samples, never show invented statistics. Confirm no new background activity; compare real-device launch, page turn, memory and battery behavior before declaring performance verified.

## Learning and privacy
The device-local profile records completed active intervals of at least one minute using the existing ReadingClock. Intervals end on focus loss or pause, so they are not whole-book sessions. History is limited to 120 recent intervals within 30 days. Manual appearance choices (normal brightness, font, font size, margins, line spacing, Midnight brightness, ink color/intensity and extra dim) are grouped by four local six-hour dayparts. At most one observation per setting/daypart/day is used. At least three distinct days and 75% agreement, both by day count and weighted agreement, are required. The most recent seven days have weight 3, days 7–13 weight 2, and older days weight 1. Numeric suggestions use an observed weighted median; categorical choices use a weighted mode. The reported confidence is weighted agreement, not a probability of correctness.

Learning is off by default. Existing enabled profiles default to Suggest. Reset and disable delete only the separate private profile, including approvals and mode; ordinary reading history, marks, books and manual preferences are unchanged. No network request or book content is needed for appearance learning; Pace is separately opt-in and uses local book identifiers. System brightness clears learned normal brightness samples and approvals. No cross-device sync.

## Modes
- Observe: learn only.
- Suggest: inspect suggestions, apply once to manual defaults, or approve an exact setting/value for its current daypart.
- Adapt: automatically apply only still-confident, exactly approved values when opening the reader. Optional Environment can additionally adjust approved brightness during reading. Each opening takes a snapshot; recreation restores that snapshot rather than recomputing it. Automatic values are reader-instance overrides, not writes to manual defaults. Existing Midnight schedule remains authoritative; Midnight values affect only the Midnight palette. No periodic typography adjustment.
- Manual lock: immediately restore manual defaults and pause adaptation across future openings, while continuing to learn. Unlocking takes effect at next opening for appearance profiles; approved environmental brightness can resume during the current opening.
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

## Environment (Phase 4)
Open GoblinSense → GoblinSense Environment → Enable environmental learning. This is a separate opt-in and works with the existing Observe, Suggest and Adapt modes. It stores only the coarse light band, local daypart, day and deliberate appearance value, not raw lux history, proximity history, book text or identifiers. Disabling Environment removes its observations and approvals without deleting Pace or the core profile. Resetting GoblinSense deletes all of them.

### Light and preferences
- Dark (<5 lux), dim (5–49 lux), indoor (50–499 lux), bright (500+ lux) are initial bands. Hysteresis prevents threshold oscillation. Actual sensors and device placement vary.
- A band must remain a candidate for six seconds, or twelve seconds for darkness. Proximity near (where available) invalidates the candidate and freezes automatic changes; after uncovering, a fresh sensor reading must stabilize. This is an obstruction heuristic, not guaranteed pocket detection.
- The ambient light listener uses a 500 ms requested sampling interval and a one-second lightweight tick while the EPUB activity is resumed and opted in. It unregisters on pause/destroy. No automatic changes while dialogs/system windows are focused or previewing a passage. Sensor absence or registration failure leaves the existing reader controls available.
- Learn only from deliberate normal brightness, paper palette, Midnight brightness and Midnight ink-color settings; no passive raw light history or training on automated changes. Normal appearance observations are ignored while the Midnight palette is active. Midnight preferences can be deliberately chosen in the staged settings preview. One observation per setting/band/daypart/day, bounded to 30 days. Require three distinct agreeing days, 75% day-count agreement and 75% recency-weighted agreement.
- Automatic brightness needs Adapt mode, no global/per-opening manual lock, and explicit exact-value approval for a light band, daypart and normal/Midnight brightness setting. New values need fresh approval. Unapproved contexts fall back to the existing manual or approved time-of-day brightness. Gradual adjustment is at most four percentage points per one-second tick. When the base is system brightness, the platform brightness setting is an approximate transition starting point; releasing the override returns control to Android and may not precisely match physical luminance.
- The existing Midnight schedule decides whether Midnight is active. Environment does not alter the schedule or automatically change fonts or palettes. It recommends learned paper/ink colors for explicit Apply once only.
- Changing brightness manually pauses ambient adjustment for the current book opening and revokes a conflicting active/contextual approval; the manual value wins. Use system brightness also clears normal environmental brightness learning. An explicit Resume action or a fresh book opening clears the per-opening lock. Rotation preserves the lock. Global GoblinSense lock and disabling Environment restore the underlying reader brightness.

### Environment acceptance
- Verify disabled by default, no new permissions/network access, and sensor absence leaves the previous reader behavior intact.
- Enable Environment on a sensor-equipped phone/tablet; test dim, indoor, bright and dark rooms, short sensor obstructions and sustained proximity. Confirm no unapproved changes.
- Collect deliberate brightness adjustments across three days for the same context. Approve a suggestion, select Adapt, then move between approved and unapproved contexts. Check smooth reader-only adjustments and fallback, without a locator or pagination change.
- Check normal and Midnight profiles independently; schedule remains authoritative. Palette recommendations are manual, never abrupt automatic color changes.
- Move the manual slider, lock/unlock, rotate, open dialogs, background/resume, disable and reset. Confirm settings priority, sensor lifecycle, and data deletion.
- Run unit tests, Android CI and physical-device tests. Sensor fidelity, actual luminance, battery impact and proximity behavior must be measured on hardware; no guarantee of Kindle-like power consumption.

## Memory (Phase 5)
Enable separately under GoblinSense → Enable reading memory. This adds a local continuity checkpoint for each book after an eligible completed active reading interval of at least one minute, at an ordinary durable reading position. The checkpoint contains the existing local book ID, completion timestamp, and SHA-256 hash of the exact saved locator JSON. No new book text, locator JSON, recap, account information or raw reading history is stored in this profile. It does not import historical activity or update while previewing passages. One record per book, up to 100 books, expiring after 365 days. The separate token prevents old intervals from restoring data after disabling or resetting. Disabling Memory removes its own data and reminder preference, not the existing reading position or Codex cache.

### Refresher and safety
- After at least two full days away, if the saved locator matches the checkpoint, a non-modal welcome-back link replaces the existing header title on normal book opening. It is absent from focused reading and preview openings, disappears on navigation, and can be long-pressed to dismiss or disabled separately. No notification or background job.
- Default depth depends on time away: quick (<7 days), standard (7–20 days), extended (21+ days). The reader can choose any depth. Refresh story now is also available in GoblinSense and the spoiler-safe Living Codex.
- The recap uses the current exact durable reading anchor, not the potentially further-ahead live page-end cutoff. An exact, unique resource match is mandatory. A unique matching CSS selector permits text strictly before that paragraph; otherwise only earlier EPUB resources are eligible. No approximate progression, fallback to whole book, metadata/premise, future aliases, or manual Codex overrides. Ambiguous resource matches or inconsistent index mapping fail closed. This is a position-based boundary, not proof the reader has read every earlier passage.
- Recent source passages and locally detected character/place/group names with their latest matching source excerpt are drawn from a bounded earlier prose window (60/140/260 indexed elements). The existing deterministic Codex name/mention engine analyzes only that window, without whole-book graph/cache or title metadata. Labels are suggestions; excerpts are not generated narrative summaries, verified plot events or inferred relationships. No LLM required. If no eligible text exists, display an unavailable state, especially for single-resource EPUBs without a usable saved selector.
- Existing Pace estimates, when available, show time remaining in the current section, not the next chapter. Recap work starts only on request, off the UI thread, with progress and cancellation on dismissal. It never navigates the book or changes the reading position.

### Memory acceptance
- Check opt-in/disable/reset, stale token rejection, expiry, no imports, and independence from Pace and Environment.
- Save an ordinary reading position after an eligible reading interval; test return after 2/7/21 days, no reminder on mismatched checkpoint or future clock, preview opening, rotation or focused mode.
- Check normal title returns when the reminder is dismissed or the reader advances. Verify the header does not add a separate row or change the resume locator.
- Verify exact selector excludes resume paragraph and future text; missing/duplicate selector limits to earlier resources, ambiguous resources return unavailable.
- Use an EPUB with distinct future-only names and passages, including multiple chapters in a single resource; assert no future source text enters the recap or entity engine. Verify manual refresh after backwards navigation uses the current anchor.
- Verify depth selection, cancellation, cached index unavailable state, and physical-device navigation/appearance on API 26 and 35.

## Deferred
Automatic palette switching, richer chapter boundaries for multiple chapters per EPUB resource, non-touch pace sampling, semantic plot summarization and verified relationship/event extraction, cross-device learning and optional export. No new release or version bump in this branch.
