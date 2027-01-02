# GoblinHoard Phase 3C: Kavita run slots

Connect through Sources > Kavita using an auth key. Open Home > Comic runs.
Add online appends a chapter, or choose More > Assign online comic on an
existing slot. The picker browses authenticated libraries, series, volumes
and chapters. Chapter-info validates supported image/archive format before
assignment. Only a chapter number and the existing opaque account-scoped
source hash are persisted, with the user's slot label. No credentials, URLs,
page files or server access are saved in the run. The picker doesn't download
a comic. Stream opens with the existing authenticated page cache.

A slot can point to either a local copy or an online chapter, not both.
Changing/clearing assignment preserves slot identity and history. Reusing
the exact same source in the same run is rejected; linked variants may
still be distinct slots. Recorded completion is evaluated across explicit
local/remote links; the run counts its slots, not unique issues globally.
Matching auth-key session is required to stream; it does not guarantee
network availability. Disconnected slots remain in place. Reconnect through
Sources before opening. Rotating auth keys changes the existing source
hash, so reassign the affected slots; stable identity migration remains
future work. No silent fallback to a different account or chapter.

Run JSON schema v2 reads v1 local-only states. Old builds cannot read v2.
Device-local run state still needs backup/sync. No new permissions or
release version bump. Single remote chapter selection per action; bulk
remote assignment, run-specific next navigation, and device/LAN testing
remain pending.
