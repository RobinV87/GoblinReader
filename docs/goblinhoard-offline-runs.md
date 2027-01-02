# GoblinHoard Phase 5D: download a run

Comic runs > select a run > Download run. Confirm unknown download sizes,
local storage and logical issue linking. Requires the matching authenticated
Kavita connection. Downloads online slots that lack an available local copy,
one chapter at a time. Stop after current issue, or stop on first failure;
each successful slot is committed before the next request. Already local
slots and unassigned placeholders are untouched. The regular library
receives the validated content-addressed CBZ. A temporary staging directory
is cleaned after each request. Free-space check is a minimum reserve, not
an accurate forecast of archive or conversion size.

Run schema v3 supports a local copy alongside the original remote reference.
Versions 1 and 2 remain readable; older readers cannot read v3. Prefer the
local file when available, fall back to the original authenticated online
chapter otherwise. Slot IDs, labels and order remain unchanged. The source
association is issue-level and does not transfer edition page indexes or
resume positions. Existing conflicting issue links are not overwritten.
Reopening a run can retry failed slots. Downloaded files are not removed
when a run is deleted. No new permission or background worker.

The library file, history link and run preference cannot commit in a
single transaction. A failure after saving a valid file/link may leave a
standalone library copy; the slot remains unmodified and can be retried.
A process kill can leave staging debris. No live background download,
bulk remote metadata scan, size prediction or release bump. Device/LAN
testing, cross-device backup and stable key rotation remain outstanding.
