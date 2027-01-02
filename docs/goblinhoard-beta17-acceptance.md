# GoblinHoard beta.17 acceptance

Candidate: 0.1.0-beta.17, versionCode 82.
Baseline: published beta.16, versionCode 81.
Engine dependency: 0.4.0-alpha.14.
Feature freeze. This is a checklist, not a record of passed tests.

## Release gates

- [ ] Release preparation PR: Android CI and GoblinGuard Security pass.
- [ ] Main commit: Android CI and GoblinGuard Security pass.
- [ ] Confirm unused release tag; manual Android CI dispatch on main.
- [ ] Signed release build, existing BookGoblin certificate pin verified,
      APK signature verification and checksum assets produced.
- [ ] Confirm published prerelease points to the exact candidate commit
      with APK, SHA-256 file and distribution ZIP.
- [ ] Compare signer with the installed beta.16 before upgrading.
- [ ] Record physical device results before any stable/RC designation.

## Device acceptance

Use a disposable library and independent backups first. Record device,
Android API, app version, steps, expected and observed behavior, and pass/fail.
Do not test failure recovery on the only copy of a real library.

| Area | Acceptance case |
| --- | --- |
| Upgrade | In-place beta.16 to beta.17, preserve books, comics, saved positions, marks, settings and Codex. Clean install separately. |
| Home | Books and Comics switch, persistent mode, pin/unpin, portrait/landscape, small screen and tablet, TalkBack and large fonts. |
| Local comics | CBZ/CBR import, page order, zoom, resume, fast page turns, damaged and oversize archive rejection. |
| Kavita | HTTPS or approved private HTTP, authenticate, stream, wrong account rejected, disconnect, key rotation requires reassigning affected slots. |
| Runs | Create local/online crossover, reserve missing slot, bulk selection, reorder, change assignment, return to run, first incomplete, no silent skip, end of run. |
| Progress | Recorded pages/session coverage, completion only with recorded coverage, rereads, separate edition page positions, explicit linked issue statistics. |
| Online/offline | Download short mixed run, stop after current chapter, retry interrupted batch, duplicate hash reuse, local file removed then stream fallback, airplane mode run reading. |
| Storage failures | Reject corrupt same-name file, no overwrite, low storage and network failure, retain previous completed downloads and unassigned slots. |
| History | Search only recorded issues, no synopsis or future issue lookup, explicit duplicate suggestions, correct unknown page estimates. |
| Companion | Signed compatible BookGoblin: consent off/on, aggregate summaries, revoke, reject incompatible signer/caller; no raw private titles exported by bridge. |
| Standalone backup | Export run/history JSON, read-back verification, malformed/oversize and unexpected-field rejection, cancel, repeat, stale preview and equal-clock conflict. |
| ZIP recovery | Metadata and full ZIP, restore onto clean test device, preserve run IDs/order/tombstones, restore actual local files only from full ZIP, older ZIP leaves run data intact. |
| GoblinSync | v3 export/recovery on two updated devices, v1/v2 input, local/NAS/Drive provider as configured, conflicting positions/records and safety ZIP. |
| Interrupted recovery | Verify ordinary callback rollback, retry same backup, inspect independent safety copy after forced process kill; do not assume distributed atomicity. |
| Performance | Compare same comic's cold open and page latency on beta.16 and beta.17; watch memory with large runs and archives. |
| Privacy | No credentials in run/history exports, no raw server URLs in run references, source keys scoped to login, opt-in companion summaries. |

## Known limitations and stop conditions

No automatic background downloads, stable identity across Kavita key
rotation, portable pins, or local-to-local edition merging. Unknown
page counts remain unknown. Metadata exports exclude comic files;
unencrypted backup files should be stored privately. Multi-store
recovery is not atomic across process death or storage failure.

Stop release if automated build, instrumentation, security, signed APK
or integrity gates fail. Stop device rollout for credential disclosure,
data loss, broken in-place upgrade, unsafe source access or
unrecoverable core reading/recovery failures. The beta may be used for
explicit device testing after release gates pass; do not call it
stable or claim independent audit/physical certification.

## Evidence log

- Feature baseline: main commit 29a71a79e98515442fc2e2d578dfa169932e5fa2.
- Release PR and final merge SHA: record after merge.
- Signed release run and asset hashes: record after publication.
- Physical phone/tablet and real Kavita/NAS results: not yet performed.
