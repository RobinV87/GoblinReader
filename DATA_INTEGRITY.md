# Alpha.48 — Data integrity

## Backup and restore

New exports use ZIP manifest version 2. The inventory includes every content-addressed publication filename and byte length; SHA-256 is encoded in the filename. A complete bounded temporary archive is constructed before opening the destination stream. On restore, a temporary archive is opened via ZipFile (central directory required), entry names/counts/sizes and CRCs are checked, and every publication's digest and publication format are validated before live writes. Missing or extra version-2 inventory entries are rejected. Version-1 backups are accepted; they lack an independent inventory, so completeness cannot be proven beyond their ZIP contents. Older app versions cannot read new v2 backups.

Restore needs temporary storage for the archive and extracted books. Limits: 16 MiB metadata, 512 MiB per publication, 8 GiB total publications, 10,000 books. Storage-provider failure during the final export copy can leave a partial destination; only a successful export should be used. Keep an older verified backup until the new backup has been tested.

All preference, session and override records are validated/planned before installation. Existing content-addressed files are checked and never overwritten. Ordinary commit failures attempt to restore the prior values of touched keys and remove newly installed books. A process kill or storage failure across the file system, preferences and SQLite is not a single atomic transaction: additions can remain. Retry with the same backup; existing publications are not overwritten. If a rollback fails, the app reports that additions may remain rather than claiming success. Do not remove your original backup.

### Merge policy

- Existing reading positions, comic options, normal/Midnight theme and settings win; missing valid settings are restored. An older backup cannot reset current progress. Optional invalid/unknown preferences are ignored; malformed critical record data fails validation.
- Bookmarks, highlights, notes, vocabulary, Personal Codex notes and library organisation use their existing versioned merge rules and tombstones. Library-added timestamps use earliest, last-read latest.
- Reading sessions deduplicate by event ID, retaining the existing 500-event-per-book cap.
- User Codex rename/hide/unhide/merge/split overrides are exported in order. Restore only where no local override history exists for that book. Generated graphs are rebuilt, not backed up; incompatible edit histories are not guessed or combined.
- Comic bookmark sets are restored when no local set exists. Downloaded/custom dictionary databases, dictionary models, server credentials, cached images and generated indices are excluded. Retain original custom dictionary files. Backups are not encrypted; store them securely.

## Reading position

Saved EPUB locators are validated structurally and against the actual publication reading order before opening. If a saved position cannot be used, the reader falls back to the existing chapter or start. Temporary jumps through notes, vocabulary, search and Codex keep the durable reading position; Stay here explicitly adopts the viewed passage. Return and preview locators survive activity recreation; session progress does not advance due to a temporary lookup. The durable location is flushed on pause. This does not claim that every publisher's locator survives a changed edition or abrupt process kill.

## Acceptance

- Export and restore cleanly on A55/Tab S9 using a library with annotations, vocabulary, personal Codex, manual entity edits, folders, comics and reading sessions.
- Restore an older backup over a newer library, repeat restore, and verify local positions and settings remain, versioned records merge without duplication, and no existing book is replaced.
- Reject truncated ZIP, incorrect checksum, wrong/missing inventory entry, malformed records and unexpected paths without installing books.
- Verify ordinary rollback failure injection using RestoreCommitTest (Android instrumentation), low storage and interrupted restore; retry the same backup.
- Verify source lookup, Stay here, back navigation, rotation, reopening and typography changes. Test actual device EPUBs and comic archives.
- JVM regression tests cover backup format, validation, preference policy, sessions and overrides. Android CI, instrumentation and manual device acceptance are pending. Offline dictionary recovery, performance, security and accessibility remain separate release-hardening work.
