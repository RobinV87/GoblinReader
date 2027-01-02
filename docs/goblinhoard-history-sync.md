# GoblinHoard Phase 1E-C: history in GoblinSync and portable ZIPs

New metadata and full library ZIP exports include the same validated
comicHistory object as the dedicated JSON export. Existing ZIP versions
1 and 2 without the field still restore without altering comic history.
ZIP format stays version 2 (additive field); use an updated Reader to
recover comic history, since older Reader releases ignore the new field.

GoblinSync exports Reader metadata schema version 2. Updated readers accept
version 1 snapshots, preserving local comic history when absent. Version 2
requires a valid comicHistory field. Older Reader sync adapters reject
version 2; update all participating devices before recovering new snapshots.
This uses existing GoblinSync configured destinations and its snapshot
backup/recovery workflow, not live bidirectional synchronization. No new
network permission, provider, credential, or automatic conflict resolution.
Existing divergent resume-position and Codex conflict checks remain.

The export is bounded by the existing 16 MiB portable metadata limit and
the GoblinSync envelope limit; failure is explicit rather than truncating.
Both recovery previews report comic counts, validate history and detect
merge conflicts before applying. Safety ZIPs include local comic history.
Restore revalidates the merge inside the comic SQLite transaction and calls
the existing Codex restore as its final callback. Ordinary downstream
exceptions roll back comic writes and the outer RestoreCommit rolls back
touched preferences and new publication files. This is NOT a single
cross-store transaction; a process kill or final commit failure can leave
additive Codex records committed. Safety ZIPs and idempotent replay support
recovery. No existing publication files or session events are overwritten.

The independent comic JSON backup remains available and does not include
other reader data. Neither backup contains raw server URLs, keys, passwords
or companion consent. Comic titles and activity are personal data; portable
ZIP/JSON are unencrypted. Existing destination/encryption settings apply
to GoblinSync.

Tests: version compatibility, malformed/duplicate snapshot keys, and
rollback on a failed downstream callback. Device acceptance still requires
two signed installations, local and Kavita history, a full/metadata ZIP,
GoblinSync backup/recover with link tombstones, repeat restore, old backup,
and a deliberately conflicting history. Credential-rotation-stable Kavita
scope and real-device validation are still outstanding.
