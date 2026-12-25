# Personal Codex

Open an entity profile in Living Codex and choose Add personal note. Notes, observations and theories are separate from automatically discovered facts. Entries may contain free text, an attached current selection, or a saved highlight. The source passage is copied as a locator and excerpt; removing a highlight does not remove its attached note. Open attached passage uses the existing return-to-reading mechanism.

Personal Codex in the book's Codex browser opens a book-wide notebook. The default view shows only notes whose verified reading boundary and attached passage are within the current spoiler scope. Notes written with whole-book context enabled are whole-book-only. The explicit Reveal all personal notes action is required to see them. Personal notes can themselves contain information learned elsewhere; the app cannot determine the semantic spoiler content of user-authored text.

Notes are keyed to the book's content identity and the exact entity ID. Renaming does not change the ID. Explicit entity merges move attached notes and conservatively advance their visibility boundary when necessary. Index rebuilds do not delete notes. If a rebuilt graph assigns a different entity ID, recover the original note from the book-wide notebook and use Attach existing Codex note from the desired profile. No fuzzy name matching silently reassigns personal data. Alias splits do not automatically redistribute notes.

The spoiler boundary records the EPUB resource, optional selector, a SHA-256 text fingerprint and an offset. Reindexing resolves the verified block instead of trusting an old ordinal. Ambiguous or unresolvable boundaries remain hidden by default. Attachment selection verifies the exact excerpt and its context; ambiguous or cross-block selections may need to be shortened before attachment. Editing/reassignment never moves the visibility boundary backward. A whole-book operation conservatively marks affected notes whole-book-only.

Notes are stored separately from the rebuildable index in the reader preferences, with 1,500 records / 2 MiB per book and 12,000 characters per note. The full library backup includes them, with validated merge, stable note IDs, deletion tombstones and conflict copies for simultaneous edits. Existing generated Codex overrides are not newly backed up by this feature; note associations are persisted independently. In the unlikely case a graph merge succeeds but note reassignment fails, the notes are still recoverable through the notebook.

## Acceptance checks

- Add multiple notes, observations and theories to different entity types; reopen and restart.
- Attach selected text and an existing highlight; verify source navigation and return-to-reading.
- Backtrack within a paragraph and across chapters; verify later notes and attached excerpts do not appear in the shielded profile or notebook.
- Save/edit in whole-book mode; verify explicit reveal is required.
- Rename, merge, split aliases, rebuild the index, reassign a note manually and confirm no notes are lost.
- Restore backup over existing notes; verify newest revision, deletion tombstones and simultaneous conflict copies.
- Confirm personal writing never affects generated facts, aliases, relationship extraction or entity classification.
- Verify phone/tablet layout and note editor behavior on device.

JVM tests exercise scope, reindexing, exact attachment boundaries, identity reassignment, validation and backup merging. UI and real-book acceptance remain separate.

## Living Codex 2.0A/B/C foundation (alpha.58)

The active Reader graph now indexes suggested names, aliases and mentions only; generated facts and co-occurrence edges are disabled in both readable-prefix and explicitly revealed whole-book modes. The previous extraction code remains isolated for legacy regression tests. Index v7 invalidates generated cache data only. Profiles expose paginated, source-linked readable mentions, personal descriptions, custom attributes, notes, observations and theories. A selection-menu Add to Codex action attaches a verified passage to a suggested entity. Nothing is submitted online.

Descriptions and attributes use the existing versioned-by-consumer Codex note JSON records, stable UUIDs, optional attribute label, verified spoiler boundary, attachment locator, timestamps and tombstones. Existing note JSON without label decodes unchanged; ordinary records retain their original encoding. The existing BackupPreferences validation/merge path includes these records in both portable backups and the GoblinSync reader adapter. Older APKs may reject the new kinds; restore using alpha.58 or newer. No shared cross-app database or new engine package is required. Generated index, app-specific EPUB anchors and entity suggestions remain Reader-owned. A future generic GoblinJournal extraction should reuse the validated record/merge model after real-device acceptance; it is not implemented here.

Acceptance: test saved description and attribute, select a passage and attach it, browse mentions with pagination, backtrack and confirm newer notes and unread passages remain hidden, restart/rebuild, restore onto a disposable installation, verify previous notes and newer profile records. Manual entity creation, durable independent entity UUID mapping, explicit linked relationships, category confirmation and the new book-wide dashboard remain subsequent phases.

## LC2C — Permanent entries (alpha.59)

Create a manual entry from Living Codex, an unmatched lookup or Add to Codex text selection. Choose a standard or custom category and optional description. Confirm a generated suggestion using Save as permanent Codex entry; existing exact-ID notes are moved atomically to the new UUID, preserving or advancing their verified spoiler boundaries. No fuzzy remapping. The saved entry is independent of the generated index and can be reopened through My Codex entries or the book journal even if the suggestion disappears or its ID changes. Names and categories can be edited without changing IDs; edits advance the scope and hide the edited entry until that reading boundary is reached again. Historical note labels stay intact. Saved profiles show literal current-name matches only, not inferred aliases; the first 1,000 matches are available in pages. Custom categories appear under All or Other in the browser. The selection picker supports saved entries and manual creation.

Entity records use the existing bounded personal record JSON, with kind entity, record ID equal to entity UUID, category label, optional exact origin ID, and the same scope/merge validation. Existing notes decode unchanged. Portable backup and GoblinSync use the existing preference adapter, no new GoblinEngine package. Restore on alpha.59 or newer; earlier APKs cannot interpret entity records. Same-time conflicting entity edits retain a separate valid UUID copy without a duplicate origin mapping; notes remain associated with the original identity. Independent concurrent adoptions are not silently merged; saved entries remain accessible from the journal. Manual deletion, explicit relationships, alias management for saved entries, export and engine generalisation are later work.

Acceptance: create a manual entry with custom category and description, confirm a suggested entry with existing notes, rename and rebuild the index, verify UUID association and source attachments, backtrack before creation/edit, create from a selected passage, restore into a disposable alpha.59+ installation. No physical-device acceptance is claimed by this implementation.
