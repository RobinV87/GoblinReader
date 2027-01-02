# GoblinHoard Phase 4A: Comic Den

Home now has a persistent Books/Comics mode switch. Books mode keeps
the existing EPUB den and its story features, with only book publications.
Comics mode has a separate dashboard, links to run editing and comic
statistics, sources and import, pinned reading orders, next incomplete
slot, recorded completion, missing/disconnected counts and upcoming slots.
A local or authenticated online next slot opens directly with explicit
run context. Missing next slots open the run editor and disconnected
ones route to Sources. No automatic skipping. Recent local comics are
clearly standalone; their saved positions are not completion claims.
Returning from a run selects the Comic Den and the existing run editor.
Reading Sanctuary remains available in Books mode; Comic Den does not
replace it or open a comic automatically.

Pins are device-local preferences (not part of portable backups yet),
and only active runs are displayed. History and run data are loaded
off the UI thread, refreshed on return from the editor, and explicitly
reloadable. Missing history produces unknown completion, not zero.
A matching connection is not proof of network availability; the
existing stream identity and authentication checks still apply.
No new permissions, schema change, release bump or external service.
Tests cover pin ordering, missing next issue, upcoming slots, disconnected
and unknown history. Physical phone/tablet testing remains outstanding.
Run backups/sync, credential rotation and remote bulk assignment remain
follow-up work. Phase 5 focuses on reading intelligence.
