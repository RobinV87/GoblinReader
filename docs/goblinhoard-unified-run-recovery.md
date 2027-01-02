# GoblinHoard Phase 6B: unified run recovery

Normal metadata and full-library ZIP exports now include the validated
comicRuns object alongside comicHistory. The verified safety ZIP created
before restoring includes the same field. ZIP format remains version 2;
the field is additive. Older ZIPs without comicRuns preserve local runs.
Older app versions may ignore this added field; use an updated reader
when restoring a run-aware ZIP. A metadata ZIP contains references,
not comic archives; a full ZIP can include the locally downloaded files.

GoblinSync exports metadata protocol v3, requiring both comicHistory
and comicRuns. Protocol v1 and v2 remain readable. Update all participating
readers before using new snapshots: old readers reject v3. Existing
16 MiB portable metadata and engine snapshot limits still apply to the
combined data. The verified local safety archive includes run data.

Recovery validates both input and merged run state before preview. The
portable restore checks that the reviewed plan is still current, then
the run store compares the expected state again at commit. GoblinSync
uses the existing closed-reader fence and recomputes its plan before
writing. Whole-run timestamps determine newer revisions; equal-clock
conflicts fail closed. No absent run is deleted and explicit tombstones
remain. The merge preview reports new, replaced, deleted, retained and
identical revisions. No credentials, source URLs or permission settings
are added. Existing run source identity checks still apply.

Run-store recovery holds its lock, commits the validated state, executes
the existing history/Codex recovery callback, and restores the original
raw run preference if the callback throws. Ordinary failures are
handled by the existing RestoreCommit, SQLite transaction and run
rollback paths. A process kill, disk failure or distributed commit
failure can still leave some stores updated; this is not a cross-store
atomic transaction. Keep the independent verified safety ZIP and
reconcile/retry. Pins remain device-local. Separate run JSON export
continues to work. Added protocol, optional-field and instrumentation
rollback tests; real signed device and NAS recovery not yet verified.
No release bump or new permission.
