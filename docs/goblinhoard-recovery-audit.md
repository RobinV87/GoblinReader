# GoblinHoard Phase 6C: focused recovery audit

Findings corrected:
- Existing offline files were trusted by name alone. Reuse now verifies
  size and SHA-256 using the same backup verifier; publish without replacing
  existing files. Stale run state is checked before download and again
  before attachment. A conflicting history link rolls back the run change.
- Dual-source slots previously looked only at the preferred local key
  when determining completion. Completion now accepts either explicitly
  attached reference within that slot, without merging global history or
  page positions. If the local file is absent, remaining-page estimates
  use the streaming edition's recorded coverage, not the missing local
  edition. Run editor rechecks local file presence before selecting it.
- Run JSON now requires exact version-specific fields and applies the
  parser budget to generated data too. Token cap accommodates 5000
  dual-source slots within the existing 4 MiB limit. Unknown fields,
  including raw URLs/credentials, are rejected. Ordinary preference-save
  failures use the existing rollback path.

Tests: dual-source completion, alternate edition workload, malformed
extra fields, maximum slot count roundtrip, checksum failure for a
same-length changed file. Existing security workflows remain unchanged.
No schema version, permission, dependency or release change.

Limitations: this is a targeted source audit, not a penetration test
or device acceptance report. A valid standalone archive can remain
after failed attachment; process death and distributed commit failure
remain non-atomic. Credential rotation still requires reassignment,
pin preferences remain device-local, and actual signed phone/tablet,
Kavita LAN/offline, storage exhaustion and cross-device recovery
acceptance remain outstanding. Run completion is logical, not proof
of identical edition page sequences. No feature additions.
