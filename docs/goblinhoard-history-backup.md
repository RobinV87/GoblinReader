# GoblinHoard Phase 1E-B: portable comic history

Settings > Storage & backup > Export comic history / Restore comic history.
Separate versioned JSON, limited to 16 MiB, 50,000 rows per collection and
2 million page observations. Includes source/edition identities, descriptive
metadata, stable session IDs, page observations and issue link tombstones.
No login credentials, raw URLs, file paths, reading positions, publication
files or sharing consent. Metadata and reading history are personal data;
the export is not encrypted. Keep it somewhere trusted.

Export uses one SQLite snapshot, validates the encoded document and verifies
the destination read-back. Import preflights strict UTF-8/JSON, validates
identity, bounds, event uniqueness and completion coverage, and previews
archive counts before applying. Restore revalidates and merges under a
single SQLite transaction. Existing events and edition identities survive;
same-ID conflicting events are rejected. Existing descriptive metadata wins.
Newer link timestamp wins, deletion wins ties, competing equal-time live
links fail closed. Local timestamps are not globally trusted clocks;
cross-device conflict review remains future work. Reimport is idempotent.
A failed restore transaction rolls back without touching EPUB preferences or
library files. The export can recover history even when files are absent.

This is deliberately separate from the existing library ZIP and GoblinSync:
there is no atomic transaction spanning the old preference and Codex stores
and the comic database. Integrating a coordinated recovery protocol and
stable Kavita identity remain subsequent work. No automatic backup or release
change. Device checks: export, restore on a second device, restore twice,
unlink and restore older backup, verify a malformed file cannot alter state,
and confirm existing EPUB reading and file restore behavior remains unchanged.
