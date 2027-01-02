# GoblinHoard Phase 3B

Comic runs > select a run > Reorder: long-press a grip and drag to a visible
row. The target row is highlighted. Release to change the preview; Save
persists one validated permutation of existing slot IDs. Cancel or Reset
preview discards edits. Up/down controls remain accessible. Scroll between
drags for long orders; continuous edge autoscroll is not implemented.

Find copy / Change copy ranks local candidates by exact title or matching
parsed series and issue number, excluding known conflicting years. Existing
assignments in the same run are excluded. Candidates without year metadata
can still be shown. No automatic assignment or edition identity inference.
Ambiguous candidates remain visible and require user selection. Missing
slots and their labels are retained. The picker caps the displayed list at
100 and supports manual search. Imported comics can be matched on reopening
the editor; no background watcher is added.

No schema, backup or release changes. Unit tests cover exact permutation
validation, preserved missing slot, suggestions and wrong issue/year.
Physical drag behavior and accessibility acceptance remain unverified.
Direct Kavita assignment and run progression are next.
