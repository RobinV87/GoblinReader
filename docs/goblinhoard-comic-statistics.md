# GoblinHoard Phase 2A: local comic statistics

Home > Comic statistics opens a dedicated local screen, independent of EPUB
stats. Periods: seven days, thirty days, calendar year and all time. Display
recorded page observations, sessions, opened issues, first completed issues,
active days, distinct edition-page coverage and activity by day/month/year.
All-time chart shows up to the latest 12 active years, totals include all.
Show exact bucket counts and top 30 series/publishers/character breakdowns.
No goals, streaks, network requests or tracking service.

Attribution uses session end in current device time zone. Future-dated
sessions are excluded from the screen. A linked remote and local copy is
one logical issue for opened and first-completion counts; edition page
indexes remain independent, and rereads count as new session activity.
Completion is first recorded completion across current links, not inferred
from last-page position. Changing links can change historical issue totals.
Local metadata is preferred per field; missing series/publisher are explicitly
unknown, unknown characters aren't invented. Multiple character groups can
overlap. The view reads a bounded database snapshot off the UI thread;
reopening or refresh reloads committed history.

No migration, backup format, permissions, signing or release version change.
No past events reconstructed. Fast reading and continuous scroll can be
undercounted by the existing conservative observation rules. Run completion,
full BookGoblin statistics and combined book/comic overview are later phases;
no conflation of estimated EPUB pages and recorded comic observations.
Tests cover linked issues, periods, rereads, future events, and missing data.
Real-device UI, signed companions, recovery and Kavita key-rotation identity
are still pending acceptance/follow-up.
