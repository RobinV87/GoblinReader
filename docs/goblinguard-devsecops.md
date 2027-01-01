# GoblinGuard security checks

The separate security workflow runs on pull requests, main, Mondays and manual dispatch. No signing keys, personal package tokens, or release publication permissions are used.

- OSV checks an inventory of resolved Android release runtime packages, including transitive dependencies. PRs scan the standalone variant. Main also scans the engine-enabled production pilot variant using only the ephemeral GitHub Actions token with packages: read. If access is denied, grant this repository Actions read access to both GoblinEngine packages; do not insert a personal token into PR jobs. An incomplete graph fails the scan. SBOM and OSV JSON are retained for 30 days.
- Gitleaks checks reachable history and the checkout with fully redacted findings. Confirm and rotate real exposed credentials before remediation; never upload raw secret reports.
- CodeQL runs Java/Kotlin security-extended queries against a standalone debug build. Results are uploaded to GitHub code scanning. The job requires security-events: write; no release or package permissions. The production-only engine source set and compiled dependency internals are not included in this static-analysis job. GitHub code scanning must be available and advanced workflow configuration must not conflict with default setup.
- Dependabot requests weekly Gradle and Actions updates. Review changes instead of auto-merging.

New workflow actions are pinned to upstream commit SHAs; OSV and Gitleaks downloads are pinned and checksum-verified. Existing Android CI, release workflows, version numbers and signing settings are unchanged. OSV findings and scanner errors fail their job; CodeQL upload success does not mean zero alerts. No security findings are suppressed. Branch protection and release gates are not modified by this change.

This inventory covers selected resolved runtime graphs, not exact signed APK contents, all Gradle plugins, native binaries or all source paths. Triage findings and verify actual device behavior before publishing. Release provenance, exact artifact inspection and mandatory security gates are follow-up work.
