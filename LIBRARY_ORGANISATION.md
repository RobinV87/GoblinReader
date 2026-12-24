# Library organisation

In Library, choose All books, Folders, Genres, Authors or Series from the first control. Sorting includes title, author, added date, recently read, reading progress and numeric series order. Use the arrow to reverse direction. Filter by reading status and EPUB/comics, and choose Covers, List or Compact view. The search box matches title, author, genre and series. View, sort and filters are stored locally.

## Custom folders

Choose Folders and + Folder. Create folders at the root or inside another folder. Edit to rename, move or delete a folder. The root folder view shows unfiled books and top-level folders; All books always displays the entire library. A folder shows its immediate child folders and directly assigned books.

Select books using their selection controls; use File in folders to assign multiple selected publications in one operation. A publication may belong to multiple folders. Removing membership or deleting a folder tree does not delete files, bookmarks, Codex notes or reading progress. Remove from device is a separate, confirmed operation. Metadata and folder memberships are keyed to the existing publication content hash, so reimporting the identical file restores the organisation.

## Smart collections and metadata

EPUB subject tags and EPUB 3 series collections/group positions are used when available; Calibre series/index is the EPUB 2 fallback. Optional ComicInfo.xml provides comic series, number, writer and genres. Missing metadata is shown in unknown/uncategorised groups. Series mode defaults to numeric reading order. Author grouping uses the stored author display string.

Open a publication's options to edit title, author, comma-separated genres, series, series number or reading status. Overrides affect the local library only and can be reset to source metadata. They do not rewrite an EPUB/CBZ or sync back to a server. Manual status overrides supplement progress, including when a publisher's final locator is not close to 100%. Existing reading-session dates seed recently-read sorting for older EPUBs; past comic opening dates that were never recorded cannot be reconstructed.

## Storage and backup

No physical folder moves or file copies are performed. The library stores bounded organisation records in the existing reader preferences. Full library backup includes folder hierarchy, memberships, overrides, and library dates/settings. Restore merges folder and book records by modification time, with folder deletion tombstones and deterministic detachment of cyclic merged hierarchies. Concurrent edits to different fields of the same book record use the newest whole record rather than field-level conflict merging. The backup retains existing local view preferences when present. BookGoblin metadata import and live synchronization are not part of this release.

## Acceptance checks

- Upgrade with an existing library and confirm progress, bookmarks, vocabulary and Codex data are unchanged.
- Create nested folders, rename and move them, reject a descendant move, and delete a folder containing a shared book.
- Assign multiple books to multiple folders; remove membership without removing book files.
- Test sort directions, format/status filtering, all three layouts, and genre/series/author grouping on phone and tablet.
- Confirm numeric series order (including fractional numbers), metadata edits, reset and backup/restore.
- Verify EPUB/Calibre and ComicInfo metadata, comics and direct bridge navigation.
- Reimport an identical book and verify existing metadata/collections persist.

JVM tests exercise data rules and metadata fixtures; Android CI and device acceptance are required before declaring the feature complete.
