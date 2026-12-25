# GoblinSync S3 — GoblinReader alpha.50

The engine-enabled signed build uses GoblinEngine 0.4.0-alpha.2. Open Settings → GoblinSync, connect to the S2 HTTPS server using the vault access token and recovery key, create a backup, then optionally enable scheduled backup. The library screen closes when entering sync settings; reopen the app afterwards so no stale in-memory library remains.

The encrypted snapshot contains whitelisted reader preferences, exact-content-ID locators, comic positions, marks/highlights/notes, vocabulary, Personal Codex notes and entity overrides, library organisation, and reading sessions. EPUB/CBZ files, server credentials, custom dictionary databases, downloaded packs, generated indices and caches are excluded. Retain your own publication files on your computer/NAS and reimport the exact same bytes to match restored content IDs. This is not a full library file sync.

Recovery accepts missing positions, retains local appearance settings and uses existing validated merge rules for annotations and library records. Differing existing positions or incompatible same-book Codex edit histories reject recovery before writes. Do not bypass these conflicts by forcing a revision. Session history merges by event ID. A local metadata-only safety ZIP is written before the existing rollback-aware restore transaction. No recovery while a reader/library activity is live. Background work never applies remote data. Snapshot maximum is 32 MiB; the existing safety ZIP metadata limit is 16 MiB.

Public no-engine builds remain available; the signed release already enables the engine. Recovery of an existing device with divergent positions is not yet a seamless handoff. No book downloads or app-to-app metadata propagation are added in this phase. Keep independent backups. Device acceptance, authenticated engine-build validation and signed upgrade checks remain required.

## Test plan

Use two disposable installations, same S2 vault, identical test EPUB bytes. Save a position, note, highlight, vocabulary entry and Codex note on the first. Back up, restore on the second, import the identical file, and verify recovered records. Repeat recovery and verify no duplicate sessions or notes. Create conflicting positions and verify recovery refuses to overwrite. Verify background jobs only upload, Wi-Fi restrictions, offline retry, reinstallation and key retention. Never clear your sole real library.

## S4 — Optional Google Drive vault

The engine alpha.3 adds a separate Google Drive vault entry in the same GoblinSync settings screen. It is optional and does not change server credentials, checkpoints or automatic server schedules. Authorize the registered Android app with your Google test account and limited drive.file scope, confirm the displayed account, and use Back up or select an exact archive to Recover. Keep the 43-character recovery key offline; it is not saved in Drive. Manual immutable-by-engine encrypted archives only, not automatic Drive sync. The same snapshot content, 32 MiB cap, merge restrictions and exclusions above apply. Keep independent backups. Test signed in-place upgrade, account authorization, wrong-key rejection, and a disposable reinstall/recovery before relying on this provider. See https://github.com/RobinV87/GoblinEngine/blob/main/docs/goblinsync-drive.md for OAuth and known limitations.

## Alpha.52 navigation fix

Alpha.51 shipped the engine dependency and sync adapter but omitted the actual Settings entry. Alpha.52 adds a prominent GoblinSync section near the top of Settings and opens the existing shared vault screen. Standalone builds display an explicit unavailable message rather than silently hiding the feature. Run SyncSettingsNavigationTest on a disposable Android device/emulator (engine-enabled build with -PgoblinEnginePilot=true) to verify the visible route into Google Drive vault; ordinary CI does not execute instrumentation. No Google credentials are needed for that navigation test. Actual authorization and recovery still require a signed registered APK and separate device acceptance.

## S5 — Standard Google Drive backups (alpha.55)

The signed engine-enabled build uses GoblinEngine 0.4.0-alpha.4. Standard Drive backup and recovery require Google authorization and confirmation, not a recovery code. Reading metadata is plaintext inside the checksummed archive (Drive still supplies its own access controls and storage encryption). Do not share backup files. Legacy encrypted archives remain readable only with their original keys, and self-hosted encryption is unchanged. No existing archive is converted or removed. Book/comic files are still excluded; Drive backups are manual, not automatic. Publish the engine package before building this consumer. Verify Google authorization, code-free backup and restore on a disposable device, preservation of old archives, wrong-key rejection for encrypted mode and signed in-place upgrade before release acceptance.
