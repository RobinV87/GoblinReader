# GoblinHoard Phase 3A: custom comic reading orders

Home > Comic runs > Create run. Add named empty slots, or choose local
comics in bulk. Search and filter on the existing library unread status.
The picker appends in selection order; Select shown uses series/issue
order. Move slots up/down, rename, assign/change/clear copies, open a
local comic, remove slots or delete the run. All mutations preserve
original files and reading history. A removed local file leaves the
assigned slot intact and visibly unavailable.

A run has stable UUID, ordered UUID slots, user labels and optional
content-hash local source IDs. No filenames or server credentials.
One source per run, but sources may be reused across multiple runs.
A placeholder never matches by title automatically. Assign imported
issues manually; different series may be mixed freely. Run deletion
keeps a tombstone for a future recovery protocol.

Run completion uses recorded completed issues in ComicEventStore,
including explicitly linked Kavita copies, not last-page percentages.
Missing and unassigned slots remain in the denominator. Library unread
filter uses the existing library status, not reconstructed history.
If history is unavailable, no completion percentage is fabricated.
Counts describe global recorded reading, not a separate per-run reread.

State is app-private, device-local, bounded versioned JSON, validated
with JsonGuard, committed on IO with stale-editor protection. Limits:
100 run records (including tombstones), 500 slots per run, 5,000 total
slots and 4 MiB. No new permission, server call or migration. No release
bump. This phase intentionally does not yet add drag ordering, automatic
matching, direct Kavita slot assignment, run-specific next navigation,
run backup/sync, pinning or the dedicated Comic Den. Those follow in
subsequent phases. Test coverage: round trip, reorder, placeholder,
assignment, invalid IDs, duplicate source, deletion, and shared issue
across runs. Physical UI acceptance is outstanding.
