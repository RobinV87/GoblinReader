# GoblinHoard Phase 3D: run-specific navigation

Open a local or Kavita comic from a run to carry that explicit run and slot
into ComicReader. The controls show run title and slot number. At the final
page, Next in run / Stream next in run follows the immediate next slot,
not the default series order. This is a user-triggered transition, not
automatic opening on page turn. Missing or disconnected next slots offer
a return to the same run; the last slot offers End of run. No skipping,
including already completed successors. Closing a run reader also returns
to the same run. Outside runs the existing series navigation is unchanged.

Continue run selects the first not-recorded-complete slot using global
comic history and explicit source links. It blocks on missing slots and
does not invent completion from last-page position. Individual Read/Stream
buttons remain available for intentional jumps and rereads. A final-page
transition flushes the existing observed session tracker; its actual
dwell/coverage rules still determine completion. No new history event
is fabricated. Because history saves asynchronously, the UI can briefly
lag the latest committed session; reopen/reload the run if needed.

Active local run context can be restored across activity recreation by
UUID lookup; remote sessions cannot survive recreation and return to the
run for explicit reconnect. Failed network transition retains the current
reader, and a late stream result is discarded if the user left the run.
No credentials or whole run serialized into activity saved state. No
schema, permission, backup or release version changes. Unit tests cover
missing, online, local, end and explicit run identity, first incomplete
selection. Real-device lifecycle/reader/stream transitions remain to be
tested. Dedicated Comic Den, stable Kavita key-rotation identity, bulk
remote assignment and run backup/sync are outstanding.
