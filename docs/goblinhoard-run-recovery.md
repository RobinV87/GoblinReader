# GoblinHoard Phase 6A: portable run recovery

Settings > Storage & backup > Export comic runs / Restore comic runs.
Export the validated run JSON, including stable run/slot IDs, ordering,
placeholders, local content hashes, authenticated opaque remote
references and deletion tombstones. Read-back SHA-256 verification checks
the exported bytes. Restore reads bounded strict UTF-8 and the existing
versioned run decoder (v1/v2/v3). It validates both input states and the
combined state before presenting counts for explicit approval.

Merge is whole-run revision based. Absent IDs are retained, newer
timestamps win, older timestamps are ignored, identical revisions are
idempotent, equal-timestamp divergent records fail closed. Newer deletion
records remain tombstones; stale backups cannot resurrect a deleted run.
A newer live revision may supersede an older tombstone. Clock skew may
affect revision ordering; this is snapshot recovery, not concurrent live
editing. No automatic slot-list merge. Compare-and-set refuses a stale
review if local state changed. No writes during preview.

No credentials, comic archives, reading history, resume positions or pin
preferences in this separate JSON; the existing history and library backup
actions are independent. Imported references do not establish file
availability or authorize network access. The backup is unencrypted and
should be stored securely. Main ZIP/GoblinSync integration and portable
pin preferences remain follow-up work. Unit tests cover independent runs,
ordered revisions, tombstones, repeated restores and conflicts. No new
permissions, dependency or release bump. Device recovery testing pending.
